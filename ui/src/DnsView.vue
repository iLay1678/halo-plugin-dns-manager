<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { VButton, VCard, VEmpty, VLoading, VModal, VPageHeader, Dialog, Toast } from '@halo-dev/components'
import { api, message, type Account, type AccountInput, type DnsRecord, type Provider, type RecordInput, type Zone } from './api'

const providers = ref<Provider[]>([])
const accounts = ref<Account[]>([])
const accountId = ref('')
const zoneId = ref('')
const zones = ref<Zone[]>([])
const records = ref<DnsRecord[]>([])
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const zoneFilter = ref('')
const filter = ref('')
const typeFilter = ref('')
const page = ref(1)
const size = 20
let generation = 0
let mounted = true
const currentAccount = computed(() => accounts.value.find(a => a.id === accountId.value))
const currentProvider = computed(() => providers.value.find(p => p.id === currentAccount.value?.provider))
const currentZone = computed(() => zones.value.find(z => z.id === zoneId.value))
const filteredZones = computed(() => zones.value.filter(z => z.name.toLowerCase().includes(zoneFilter.value.toLowerCase())))
const matched = computed(() => records.value.filter(r => (!typeFilter.value || r.type === typeFilter.value) &&
  [r.name, r.type, ...r.values, r.comment].join(' ').toLowerCase().includes(filter.value.toLowerCase())))
const maxPage = computed(() => Math.max(1, Math.ceil(matched.value.length / size)))
const displayed = computed(() => matched.value.slice((page.value - 1) * size, page.value * size))
const recordTypes = computed(() => Array.from(new Set(records.value.map(r => r.type))).sort())
watch([filter,typeFilter], () => page.value=1)
watch(maxPage, p => { if (page.value > p) page.value=p })
const ttlLabel = (record: DnsRecord) => record.ttl === 1 && currentProvider.value?.proxy ? '自动' : String(record.ttl)
const providerLabel = (id: string) => providers.value.find(p => p.id === id)?.label ?? id
async function loadAccounts(preferred = '') {
  const g = ++generation
  loading.value = true; error.value = ''
  try {
    const [p,a] = await Promise.all([api.providers(),api.accounts()])
    if (g !== generation || !mounted) return
    providers.value=p; accounts.value=a
    const selection=preferred || accountId.value
    if(a.some(x=>x.id===selection)) accountId.value=selection
    else accountId.value=a[0]?.id ?? ''
    if(accountId.value) await loadZones()
    else { zones.value=[];records.value=[];zoneId.value='' }
  } catch(e) {if(g===generation) error.value=message(e)}
  finally {if(g===generation) loading.value=false}
}
async function selectAccount(id: string) {
  if(busy.value) return
  accountId.value=id; zoneId.value=''; zoneFilter.value=''
  await loadZones()
}
async function loadZones() {
  const id=accountId.value
  const g=++generation
  records.value=[];zones.value=[];error.value='';loading.value=true
  if(!id) {loading.value=false;return}
  try {
    const z=await api.zones(id)
    if(g!==generation||!mounted) return
    zones.value=z.sort((a,b)=>a.name.localeCompare(b.name))
    zoneId.value=z.some(x=>x.id===zoneId.value)?zoneId.value:(zones.value[0]?.id ?? '')
    if(zoneId.value) await loadRecords()
  } catch(e) {if(g===generation){error.value=message(e);zoneId.value=''}}
  finally {if(g===generation) loading.value=false}
}
async function selectZone(id:string) {
  if(busy.value) return
  zoneId.value=id;filter.value='';typeFilter.value=''
  await loadRecords()
}
async function loadRecords() {
  const a=accountId.value,z=zoneId.value
  const g=++generation
  error.value='';records.value=[];page.value=1;loading.value=true
  try{
    if(!a||!z)return
    const rs=await api.records(a,z)
    if(g===generation&&mounted) records.value=rs.sort((a,b)=>a.name.localeCompare(b.name)||a.type.localeCompare(b.type))
  }catch(e){if(g===generation)error.value=message(e)}
  finally{if(g===generation)loading.value=false}
}
onMounted(()=>void loadAccounts())
onBeforeUnmount(()=>{mounted=false;generation++})

const accountEdit=ref<Account | null>(null)
const showAccount=ref(false)
const accountForm=reactive<AccountInput>({ name:'',provider:'cloudflare',region:'',accessKey:'',secretKey:'' })
const formProvider=computed(()=>providers.value.find(p=>p.id===accountForm.provider))
const accountError=ref('')
function openAccount(a:Account|null=null){
  accountEdit.value=a;accountError.value=''
  const provider=a?.provider ?? providers.value[0]?.id ?? 'cloudflare'
  Object.assign(accountForm,{name:a?.name??'',provider,region:a?.region??providers.value.find(p=>p.id===provider)?.regionDefault??'',accessKey:'',secretKey:''})
  showAccount.value=true
}
watch(()=>accountForm.provider,(id,old)=>{
  if(!showAccount.value||accountEdit.value||id===old)return
  accountForm.region=providers.value.find(p=>p.id===id)?.regionDefault??''
  accountForm.accessKey='';accountForm.secretKey=''
})
function closeAccount(){if(busy.value)return;showAccount.value=false;accountForm.accessKey='';accountForm.secretKey=''}
async function saveAccount(){
  if(busy.value)return
  busy.value=true;accountError.value=''
  try{
    const input={...accountForm}
    const saved=accountEdit.value?await api.updateAccount(accountEdit.value.id,input):await api.addAccount(input)
    accountForm.accessKey='';accountForm.secretKey='';showAccount.value=false
    Toast.success('账户已保存，正在读取域名')
    await loadAccounts(saved.id)
  }catch(e){accountError.value=message(e)}
  finally{busy.value=false}
}
function removeAccount(a:Account){
  Dialog.warning({title:'移除 DNS 账户',description:'移除 '+a.name+' 的本地凭据？不会删除云端域名或解析记录。',
    confirmText:'移除账户',cancelText:'取消',onConfirm:async()=>{
      if(busy.value)return
      busy.value=true
      try{await api.deleteAccount(a.id);Toast.success('账户已移除');await loadAccounts()}
      catch(e){error.value=message(e)}
      finally{busy.value=false}
    }})
}

const showRecord=ref(false)
const editing=ref<DnsRecord|null>(null)
const recordForm=reactive({name:'',type:'A',ttl:300,values:'',proxied:false,comment:''})
const recordError=ref('')
const canProxy=computed(()=>!!currentProvider.value?.proxy && ['A','AAAA','CNAME'].includes(recordForm.type))
const valueHelp=computed(()=>recordForm.type==='MX'?'格式：10 mail.example.com（优先级 + 邮件服务器）':
  recordForm.type==='TXT'?'例如 v=spf1 ...；支持 DNS 文本。':
  recordForm.type==='CNAME'?'目标域名，例如 example.net':recordForm.type==='AAAA'?'例如 2001:db8::1':recordForm.type==='A'?'例如 192.0.2.10':'目标域名，例如 ns1.example.net')
watch(()=>recordForm.type,()=>{if(!canProxy.value)recordForm.proxied=false})
function openRecord(r:DnsRecord|null=null){
  if(!currentZone.value||!currentProvider.value)return
  recordError.value='';editing.value=r
  Object.assign(recordForm,{name:r?.name??'@',type:r?.type??'A',ttl:r?.ttl??300,values:r?.values.join('\n')??'',proxied:r?.proxied??false,comment:r?.comment??''})
  showRecord.value=true
}
function closeRecord(){if(!busy.value)showRecord.value=false}
async function saveRecord(){
  if(busy.value||!currentAccount.value||!currentZone.value)return
  const a=accountId.value,z=zoneId.value,prior=editing.value
  const values=recordForm.type==='TXT'&&!currentProvider.value?.multipleValues?
    [recordForm.values]:recordForm.values.split(/\r?\n/).filter(v=>v.trim())
  const input:RecordInput={name:recordForm.name,type:recordForm.type,ttl:canProxy.value&&recordForm.proxied?1:Number(recordForm.ttl),
    values,proxied:canProxy.value&&recordForm.proxied,comment:recordForm.comment,revision:prior?.revision}
  busy.value=true;recordError.value=''
  try{
    if(prior)await api.updateRecord(a,z,prior.id,input)
    else await api.addRecord(a,z,input)
    showRecord.value=false;Toast.success('变更请求已提交至 DNS 服务商');await loadRecords()
  }catch(e){recordError.value=message(e)}
  finally{busy.value=false}
}
function removeRecord(r:DnsRecord){
  const a=accountId.value,z=zoneId.value
  Dialog.warning({title:'确认删除解析记录',description:'将从 '+currentAccount.value?.name+' / '+currentZone.value?.name+' 删除 '+r.type+' '+r.name+' → '+r.values.join('、')+'。此操作可能影响服务。',
    confirmText:'删除解析记录',cancelText:'取消',onConfirm:async()=>{
      if(busy.value||a!==accountId.value||z!==zoneId.value)return
      busy.value=true
      try{await api.deleteRecord(a,z,r.id,r.revision);Toast.success('删除请求已提交至 DNS 服务商');await loadRecords()}
      catch(e){error.value=message(e)}
      finally{busy.value=false}
    }})
}
</script>

<template>
  <VPageHeader title="DNS 管理">
    <template #actions><VButton type="primary" :disabled="busy || loading" @click="openAccount()">添加 DNS 账户</VButton></template>
  </VPageHeader>
  <div class="dns-wrap">
    <div class="dns-intro">
      <div><p class="dns-kicker">DOMAIN NAME SYSTEM</p><h1>统一管理域名解析</h1><p>在同一个控制台管理不同服务商的公网域名与解析记录。</p></div>
      <div class="dns-counts"><div><strong>{{ accounts.length }}</strong><span>DNS 账户</span></div><div><strong>{{ zones.length }}</strong><span>当前账户域名</span></div><div><strong>{{ records.length }}</strong><span>当前域名记录</span></div></div>
    </div>
    <div v-if="error" class="dns-error" role="alert">{{error}} <VButton size="sm" :disabled="busy || loading" @click="loadAccounts()">重新加载</VButton></div>
    <div class="dns-grid">
      <VCard class="dns-side">
        <div class="dns-panel-title"><h2>DNS 账户</h2><button class="dns-link" :disabled="busy||loading" @click="openAccount()">＋ 添加</button></div>
        <div v-if="accounts.length===0" class="dns-muted">尚未添加账户。先配置服务商 API 凭据。</div>
        <div v-for="a in accounts" :key="a.id" class="dns-account" :class="{ selected: accountId===a.id }">
          <button class="dns-account-name" :disabled="busy||loading" @click="selectAccount(a.id)">
            <span class="dns-provider-logo" :class="a.provider">{{ a.provider==='cloudflare'?'CF':'HW' }}</span>
            <span><strong>{{ a.name }}</strong><small>{{ providerLabel(a.provider) }} {{ a.region }}</small></span>
          </button>
          <div class="dns-mini"><button :disabled="busy||loading" @click="openAccount(a)">设置</button><button :disabled="busy||loading" @click="removeAccount(a)">移除</button></div>
        </div>
        <div v-if="currentAccount" class="dns-zones">
          <div class="dns-panel-title"><h2>托管域名</h2><button class="dns-link" :disabled="busy||loading" @click="loadZones()">刷新</button></div>
          <input v-model="zoneFilter" class="dns-input" placeholder="搜索域名" aria-label="搜索域名">
          <div v-if="!filteredZones.length && !loading" class="dns-muted">没有匹配的域名</div>
          <button v-for="z in filteredZones" :key="z.id" class="dns-zone" :class="{selected:zoneId===z.id}" :disabled="busy||loading" @click="selectZone(z.id)">{{z.name}}<small>{{z.status}}</small></button>
        </div>
      </VCard>
      <VCard class="dns-main">
        <VLoading v-if="loading" />
        <VEmpty v-else-if="!currentZone" title="选择 DNS 域名" message="添加 DNS 账户后，选择左侧托管域名以管理解析记录。"/>
        <template v-else>
          <div class="dns-top"><div><p class="dns-kicker">{{currentProvider?.label}}</p><h2>{{currentZone.name}}</h2><p class="dns-muted">实时读取云端解析记录。变更提交后可能需要等待 DNS 生效。</p></div>
            <div class="dns-actions"><VButton :disabled="busy" @click="loadRecords()">刷新</VButton><VButton type="primary" :disabled="busy||!!error" @click="openRecord()">添加解析</VButton></div>
          </div>
          <div class="dns-filters"><input v-model="filter" class="dns-input" placeholder="搜索主机记录、值或备注" aria-label="搜索解析"><select v-model="typeFilter" class="dns-input" aria-label="筛选记录类型"><option value="">全部类型</option><option v-for="t in recordTypes" :key="t">{{t}}</option></select><span class="dns-muted">{{matched.length}} 条记录</span></div>
          <div class="dns-table-scroll">
          <table class="dns-table">
            <thead><tr><th>类型</th><th>名称</th><th>记录值</th><th>TTL</th><th v-if="currentProvider?.proxy">代理状态</th><th v-else>线路 / 状态</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="r in displayed" :key="r.id">
                <td><span class="dns-type">{{r.type}}</span></td><td class="dns-dnsname">{{r.name}}<small v-if="r.comment">{{r.comment}}</small></td>
                <td class="dns-values"><div v-for="(v,i) in r.values" :key="i">{{v}}</div></td><td>{{ ttlLabel(r) }}</td>
                <td v-if="currentProvider?.proxy"><span v-if="['A','AAAA','CNAME'].includes(r.type)" :class="r.proxied?'dns-orange':'dns-gray'">{{ r.proxied ? '● 已代理' : '○ 仅 DNS' }}</span><span v-else>—</span></td>
                <td v-else>{{r.line==='default_view'?'默认':r.line}}<small>{{r.status}}</small></td>
                <td><div v-if="r.editable" class="dns-row-actions"><button :disabled="busy" @click="openRecord(r)">编辑</button><button class="dns-danger" :disabled="busy" @click="removeRecord(r)">删除</button></div><span v-else class="dns-muted">只读</span></td>
              </tr>
              <tr v-if="!displayed.length"><td colspan="6" class="dns-muted dns-empty">没有匹配的解析记录</td></tr>
            </tbody>
          </table>
          </div>
          <div class="dns-pagination"><button :disabled="page<=1||busy" @click="page--">上一页</button><span>{{page}} / {{maxPage}}</span><button :disabled="page>=maxPage||busy" @click="page++">下一页</button></div>
          <p class="dns-muted dns-note">系统记录、特殊记录类型、华为云别名及高级线路只读，避免误改服务配置。</p>
        </template>
      </VCard>
    </div>
  </div>

  <VModal v-if="showAccount" :title="accountEdit?'编辑 DNS 账户':'添加 DNS 账户'" :width="560" @close="closeAccount">
    <FormKit id="dns-account-form" type="form" :actions="false" :disabled="busy" @submit="saveAccount">
      <FormKit v-model="accountForm.name" name="accountName" label="账户名称" type="text" validation="required|length:1,80" placeholder="例如 我的 Cloudflare"/>
      <FormKit v-model="accountForm.provider" name="provider" label="DNS 服务商" type="select" :disabled="!!accountEdit||busy" :options="providers.map(p=>({label:p.label,value:p.id}))" validation="required"/>
      <FormKit v-if="formProvider?.regionDefault" v-model="accountForm.region" name="region" type="text" label="区域 ID" validation="required" :help="'例如 '+formProvider.regionDefault"/>
      <FormKit v-if="formProvider?.accessKeyLabel" v-model="accountForm.accessKey" name="accessKey" type="password" :label="formProvider.accessKeyLabel" :validation="accountEdit?'':'required'" :help="accountEdit?'留空保留现有密钥':''" autocomplete="new-password"/>
      <FormKit v-model="accountForm.secretKey" name="secretKey" type="password" :label="formProvider?.secretLabel??'密钥'" :validation="accountEdit?'':'required'" :help="accountEdit?'留空保留现有密钥':'仅保存在 Halo 服务端 Secret，不会回显。'" autocomplete="new-password"/>
      <p v-if="accountError" role="alert" class="dns-error">{{accountError}}</p>
      <p class="dns-muted">使用最小 DNS 权限的凭据。保存后会尝试读取托管域名，不会修改 DNS。</p>
      <VButton type="primary" :loading="busy" :disabled="busy" @click="saveAccount">保存账户</VButton>
    </FormKit>
  </VModal>
  <VModal v-if="showRecord" :title="editing?'编辑解析记录':'添加解析记录'" :width="620" @close="closeRecord">
    <div class="dns-record-context">{{currentAccount?.name}} / {{currentZone?.name}}</div>
    <FormKit id="dns-record-form" type="form" :actions="false" :disabled="busy" @submit="saveRecord">
      <FormKit v-model="recordForm.type" name="recordType" label="解析类型" type="select" :disabled="!!editing||busy" :options="currentProvider?.types??[]" validation="required"/>
      <FormKit v-model="recordForm.name" name="host" label="主机记录" type="text" validation="required" help="@ 代表根域名，www 代表子域名，也可填写完整域名。"/>
      <FormKit v-model="recordForm.values" name="recordValues" :type="currentProvider?.multipleValues?'textarea':'text'" label="记录值" validation="required" :help="valueHelp+(currentProvider?.multipleValues?'；多个记录值每行一个。':'')"/>
      <FormKit v-if="canProxy" v-model="recordForm.proxied" name="proxied" type="checkbox" label="通过 Cloudflare 代理（橙云）"/>
      <FormKit v-if="!recordForm.proxied" v-model="recordForm.ttl" name="ttl" type="number" label="TTL（秒）" validation="required|min:1|max:86400" :help="currentProvider?.proxy?'1 表示自动，其他 TTL 取决于账户套餐。':'1 至 86400 秒。'"/>
      <p v-else class="dns-muted">开启代理后 TTL 使用自动设置。</p>
      <FormKit v-model="recordForm.comment" name="comment" type="text" label="备注" validation="length:0,100"/>
      <p v-if="editing" class="dns-muted">当前记录：{{editing.values.join('、')}}，TTL {{editing.ttl}}</p>
      <p v-if="recordError" role="alert" class="dns-error">{{recordError}}</p>
      <p class="dns-muted">保存将直接修改服务商 DNS 记录，请核对域名和记录值。</p>
      <VButton type="primary" :loading="busy" :disabled="busy" @click="saveRecord">{{editing?'确认修改':'确认添加'}}</VButton>
    </FormKit>
  </VModal>
</template>
<style scoped>
.dns-wrap{padding:16px 20px 24px;display:flex;flex-direction:column;gap:16px}
.dns-intro{display:flex;justify-content:space-between;align-items:center;gap:24px;background:linear-gradient(120deg,#0f3a69,#1a68b1);color:#fff;border-radius:12px;padding:22px 26px}
.dns-intro h1{font-size:24px;font-weight:650;margin:4px 0 8px}.dns-intro p{margin:0;opacity:.85}.dns-kicker{font-size:11px;font-weight:700;letter-spacing:.09em;text-transform:uppercase}
.dns-counts{display:flex;gap:24px;flex-shrink:0}.dns-counts div{display:flex;flex-direction:column;gap:2px;min-width:76px}.dns-counts strong{font-size:26px}.dns-counts span{font-size:12px;opacity:.8}
.dns-grid{display:grid;grid-template-columns:280px minmax(0,1fr);gap:16px;align-items:start}.dns-side,.dns-main{min-width:0;padding:16px}
.dns-panel-title{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}.dns-panel-title h2{font-size:15px;font-weight:650}
.dns-account{border:1px solid #94a3b844;border-radius:8px;padding:8px;margin-bottom:8px}.dns-account.selected,.dns-zone.selected{border-color:#3b82f6;background:#3b82f610}
.dns-account-name{display:flex;gap:9px;text-align:left;align-items:center;width:100%;background:none;border:0;padding:0}.dns-account-name strong{display:block;overflow-wrap:anywhere}.dns-account-name small,.dns-table small{display:block;font-size:11px;color:#8490a3;overflow-wrap:anywhere}.dns-provider-logo{display:grid;place-items:center;background:#e2e8f0;color:#334155;border-radius:6px;width:32px;height:32px;flex-shrink:0;font-weight:700;font-size:12px}.dns-provider-logo.cloudflare{background:#ffedd5;color:#c2410c}.dns-provider-logo.huaweicloud{background:#fee2e2;color:#b91c1c}
.dns-mini{display:flex;justify-content:flex-end;gap:12px;font-size:12px;margin-top:6px}.dns-link,.dns-mini button,.dns-row-actions button{color:#3b82f6;background:none;border:0;cursor:pointer}.dns-zones{margin-top:20px;border-top:1px solid #94a3b844;padding-top:16px}.dns-zone{display:block;width:100%;text-align:left;background:none;border:1px solid transparent;border-radius:7px;padding:8px 10px;margin-top:5px;overflow-wrap:anywhere}.dns-zone small{display:block;font-size:11px;color:#8490a3}
.dns-top{display:flex;justify-content:space-between;align-items:start;gap:12px;margin-bottom:18px}.dns-top h2{font-size:20px;font-weight:650;overflow-wrap:anywhere;margin:3px 0}.dns-actions{display:flex;gap:8px;flex-shrink:0}.dns-muted{font-size:12px;color:#8490a3;line-height:1.5}.dns-filters{display:flex;gap:8px;align-items:center;margin-bottom:12px}.dns-input{border:1px solid #94a3b870;border-radius:6px;padding:8px 10px;background:transparent;color:inherit;min-width:0;width:100%;font-size:13px}.dns-filters input{flex:1}.dns-filters select{width:125px}.dns-filters span{white-space:nowrap}
.dns-table-scroll{overflow-x:auto}.dns-table{width:100%;border-collapse:collapse;font-size:13px;min-width:630px}.dns-table th{text-align:left;font-size:11px;text-transform:uppercase;color:#8490a3;font-weight:600;padding:9px 8px;border-bottom:1px solid #94a3b855}.dns-table td{padding:12px 8px;border-bottom:1px solid #94a3b82c;vertical-align:top}.dns-dnsname{max-width:200px;overflow-wrap:anywhere;font-weight:500}.dns-values{max-width:260px;overflow-wrap:anywhere;white-space:pre-wrap}.dns-values div+div{margin-top:4px}.dns-type{display:inline-block;padding:2px 6px;border-radius:4px;background:#64748b20;font-size:11px;font-weight:650}.dns-orange{color:#ea580c;white-space:nowrap}.dns-gray{color:#8490a3;white-space:nowrap}.dns-row-actions{display:flex;gap:8px;white-space:nowrap}.dns-row-actions .dns-danger{color:#dc2626}.dns-empty{text-align:center}.dns-pagination{display:flex;justify-content:flex-end;gap:14px;margin:14px 0 8px;font-size:12px;align-items:center}.dns-pagination button{padding:5px 9px;border:1px solid #94a3b860;border-radius:4px;background:none}.dns-note{margin-top:12px}.dns-error{border:1px solid #dc26264d;border-radius:6px;color:#dc2626;padding:10px;display:flex;justify-content:space-between;align-items:center;gap:8px;font-size:13px;margin:6px 0}.dns-record-context{padding:10px;background:#3b82f611;border-radius:6px;margin-bottom:14px;font-size:13px}.dns-account button:disabled,.dns-zone:disabled,.dns-pagination button:disabled,.dns-row-actions button:disabled,.dns-link:disabled{opacity:.5;cursor:not-allowed}
@media(max-width:950px){.dns-grid{grid-template-columns:1fr}.dns-intro{align-items:flex-start;flex-direction:column}.dns-side{max-height:430px;overflow:auto}}@media(max-width:600px){.dns-wrap{padding:10px}.dns-intro{padding:16px}.dns-counts{gap:12px}.dns-counts strong{font-size:20px}.dns-top{flex-direction:column}.dns-filters{flex-wrap:wrap}}
</style>
