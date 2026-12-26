<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { VButton, VCard, VEmpty, VLoading, VModal, VPageHeader, VPageShell, VTag, Dialog, Toast } from '@halo-dev/components'
import { api, message, type Account, type AccountInput, type DnsRecord, type Provider, type RecordInput, type Zone } from './api'
import { defaultRecordType, initialRegion, providerAbbreviation, recordComment, siteOptions, supportsComment } from './form-model'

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
const viewportWidth = ref(typeof window === 'undefined' ? 1024 : window.innerWidth)
const accountModalWidth = computed(() => Math.min(460, Math.max(0, viewportWidth.value - 24)))
const recordModalWidth = computed(() => Math.min(520, Math.max(0, viewportWidth.value - 24)))
function updateViewport(){ viewportWidth.value = window.innerWidth }
onMounted(()=>{window.addEventListener('resize',updateViewport);void loadAccounts()})
onBeforeUnmount(()=>{window.removeEventListener('resize',updateViewport);mounted=false;generation++})

const accountEdit=ref<Account | null>(null)
const showAccount=ref(false)
const accountForm=reactive<AccountInput>({ name:'',provider:'cloudflare',region:'',accessKey:'',secretKey:'' })
const formProvider=computed(()=>providers.value.find(p=>p.id===accountForm.provider))
const accountError=ref('')
const regionOptions=computed(()=>siteOptions(formProvider.value))
const regionNeedsConfirmation=computed(()=>!!accountEdit.value && regionOptions.value.length>0 &&
  !regionOptions.value.some(o=>o.value===accountEdit.value?.region))
const revealAccessKey=ref(false)
const revealSecretKey=ref(false)
function openAccount(a:Account|null=null){
  accountEdit.value=a;accountError.value=''
  const provider=a?.provider ?? providers.value[0]?.id ?? 'cloudflare'
  Object.assign(accountForm,{name:a?.name??'',provider,region:initialRegion(providers.value.find(p=>p.id===provider),a),accessKey:'',secretKey:''})
  revealAccessKey.value=false;revealSecretKey.value=false
  showAccount.value=true
}
watch(()=>accountForm.provider,(id,old)=>{
  if(!showAccount.value||accountEdit.value||id===old)return
  accountForm.region=initialRegion(providers.value.find(p=>p.id===id))
  accountForm.accessKey='';accountForm.secretKey='';revealAccessKey.value=false;revealSecretKey.value=false
})
function closeAccount(){if(busy.value)return;showAccount.value=false;accountForm.accessKey='';accountForm.secretKey='';revealAccessKey.value=false;revealSecretKey.value=false}
async function saveAccount(){
  if(busy.value)return
  busy.value=true;accountError.value=''
  try{
    const input={...accountForm}
    const saved=accountEdit.value?await api.updateAccount(accountEdit.value.id,input):await api.addAccount(input)
    accountForm.accessKey='';accountForm.secretKey='';revealAccessKey.value=false;revealSecretKey.value=false;showAccount.value=false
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
const canComment=computed(()=>supportsComment(currentProvider.value))
const canProxy=computed(()=>!!currentProvider.value?.proxy && ['A','AAAA','CNAME'].includes(recordForm.type))
const valueHelp=computed(()=>recordForm.type==='MX'?'格式：10 mail.example.com（优先级 + 邮件服务器）':
  recordForm.type==='TXT'?'例如 v=spf1 ...；支持 DNS 文本。':
  recordForm.type==='CNAME'?'目标域名，例如 example.net':recordForm.type==='AAAA'?'例如 2001:db8::1':recordForm.type==='A'?'例如 192.0.2.10':'目标域名，例如 ns1.example.net')
watch(()=>recordForm.type,()=>{if(!canProxy.value)recordForm.proxied=false})
function openRecord(r:DnsRecord|null=null){
  if(!currentZone.value||!currentProvider.value)return
  recordError.value='';editing.value=r
  Object.assign(recordForm,{name:r?.name??'@',type:r?.type??defaultRecordType(currentProvider.value),ttl:r?.ttl??300,values:r?.values.join('\n')??'',proxied:r?.proxied??false,comment:r?.comment??''})
  showRecord.value=true
}
function closeRecord(){if(!busy.value)showRecord.value=false}
async function saveRecord(){
  if(busy.value||!currentAccount.value||!currentZone.value)return
  const a=accountId.value,z=zoneId.value,prior=editing.value
  const values=recordForm.type==='TXT'&&!currentProvider.value?.multipleValues?
    [recordForm.values]:recordForm.values.split(/\r?\n/).filter(v=>v.trim())
  const input:RecordInput={name:recordForm.name,type:recordForm.type,ttl:canProxy.value&&recordForm.proxied?1:Number(recordForm.ttl),
    values,proxied:canProxy.value&&recordForm.proxied,comment:recordComment(currentProvider.value,recordForm.comment,prior),revision:prior?.revision}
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
  <VPageShell>
  <template #header>
  <VPageHeader title="DNS 管理">
    <template #actions><VButton color="primary" variant="solid" :disabled="busy || loading" @click="openAccount()">添加 DNS 账户</VButton></template>
  </VPageHeader>
  </template>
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
            <span class="dns-provider-logo" :class="a.provider">{{ providerAbbreviation(a.provider) }}</span>
            <span><strong>{{ a.name }}</strong><small>{{ providerLabel(a.provider) }} {{ a.region }}</small></span>
          </button>
          <div class="dns-mini"><button :disabled="busy||loading" @click="openAccount(a)">设置</button><button :disabled="busy||loading" @click="removeAccount(a)">移除</button></div>
        </div>
        <div v-if="currentAccount" class="dns-zones">
          <div class="dns-panel-title"><h2>托管域名</h2><button class="dns-link" :disabled="busy||loading" @click="loadZones()">刷新</button></div>
          <div class="dns-input-frame"><input v-model="zoneFilter" class="dns-input" placeholder="搜索域名" aria-label="搜索域名"></div>
          <div v-if="!filteredZones.length && !loading" class="dns-muted">没有匹配的域名</div>
          <button v-for="z in filteredZones" :key="z.id" class="dns-zone" :class="{selected:zoneId===z.id}" :disabled="busy||loading" @click="selectZone(z.id)">{{z.name}}<small>{{z.status}}</small></button>
        </div>
      </VCard>
      <VCard class="dns-main">
        <VLoading v-if="loading" />
        <VEmpty v-else-if="!currentZone" title="选择 DNS 域名" message="添加 DNS 账户后，选择左侧托管域名以管理解析记录。"/>
        <template v-else>
          <div class="dns-top"><div><p class="dns-kicker">{{currentProvider?.label}}</p><h2>{{currentZone.name}}</h2><p class="dns-muted">实时读取云端解析记录。变更提交后可能需要等待 DNS 生效。</p></div>
            <div class="dns-actions"><VButton :disabled="busy" @click="loadRecords()">刷新</VButton><VButton color="primary" variant="solid" :disabled="busy||!!error" @click="openRecord()">添加解析</VButton></div>
          </div>
          <div class="dns-filters"><div class="dns-input-frame"><input v-model="filter" class="dns-input" placeholder="搜索主机记录、值或备注" aria-label="搜索解析"></div><div class="dns-input-frame dns-type-filter"><select v-model="typeFilter" class="dns-input" aria-label="筛选记录类型"><option value="">全部类型</option><option v-for="t in recordTypes" :key="t">{{t}}</option></select></div><span class="dns-muted">{{matched.length}} 条记录</span></div>
          <div class="dns-table-scroll">
          <table class="dns-table">
            <thead><tr><th>类型</th><th>名称</th><th>记录值</th><th>TTL</th><th v-if="currentProvider?.proxy">代理状态</th><th v-else>线路 / 状态</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="r in displayed" :key="r.id">
                <td><VTag color="neutral" variant="soft" size="sm">{{r.type}}</VTag></td><td class="dns-dnsname">{{r.name}}<small v-if="r.comment">{{r.comment}}</small></td>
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

  </VPageShell>

  <VModal v-if="showAccount" :visible="showAccount" :before-close="()=>!busy" @update:visible="value=>{if(!value) closeAccount()}" :title="accountEdit?'编辑 DNS 账户':'添加 DNS 账户'" :width="accountModalWidth" :body-class="['dns-modal-body']">
    <form id="dns-account-form" class="dns-modal-form" @submit.prevent="saveAccount">
      <fieldset :disabled="busy" class="dns-modal-fields">
        <div class="dns-field">
          <label for="dns-account-name">账户名称 <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><input id="dns-account-name" v-model="accountForm.name" class="dns-control" name="accountName" type="text" required maxlength="80" placeholder="例如 我的 DNS 账户" autocomplete="off"></div>
        </div>
        <div class="dns-field">
          <label for="dns-account-provider">DNS 服务商 <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><select id="dns-account-provider" v-model="accountForm.provider" class="dns-control dns-select" name="provider" :disabled="!!accountEdit" required>
            <option v-for="provider in providers" :key="provider.id" :value="provider.id">{{ provider.label }}</option>
          </select></div>
        </div>
        <div v-if="regionOptions.length" class="dns-field">
          <label for="dns-account-region">{{ formProvider?.id==='huaweicloud'?'华为云站点':'服务区域' }} <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><select id="dns-account-region" v-model="accountForm.region" class="dns-control dns-select" name="region" required aria-describedby="dns-region-help">
            <option value="" disabled>请选择站点</option>
            <option v-for="region in regionOptions" :key="region.value" :value="region.value">{{ region.label }}</option>
          </select></div>
          <p id="dns-region-help" class="dns-help" :class="{ 'dns-field-warning':regionNeedsConfirmation }">
            {{ regionNeedsConfirmation?'历史区域不再适用，请核对凭据所属站点并明确选择后保存。':'选择凭据所属的站点，系统使用该站点固定的公网 DNS 区域。' }}
          </p>
        </div>
        <div v-if="formProvider?.accessKeyLabel" class="dns-field">
          <label for="dns-account-access">{{ formProvider.accessKeyLabel }} <span v-if="!accountEdit" aria-hidden="true">*</span></label>
          <div class="dns-password-field dns-control-frame">
            <input id="dns-account-access" v-model="accountForm.accessKey" class="dns-control" name="accessKey" :type="revealAccessKey?'text':'password'" :required="!accountEdit" autocomplete="new-password">
            <button type="button" class="dns-reveal" :aria-label="revealAccessKey?'隐藏访问密钥':'显示访问密钥'" :aria-pressed="revealAccessKey" @click="revealAccessKey=!revealAccessKey">{{ revealAccessKey?'隐藏':'显示' }}</button>
          </div>
          <p v-if="accountEdit" class="dns-help">留空保留现有密钥。</p>
        </div>
        <div class="dns-field">
          <label for="dns-account-secret">{{formProvider?.secretLabel??'密钥'}} <span v-if="!accountEdit" aria-hidden="true">*</span></label>
          <div class="dns-password-field dns-control-frame">
            <input id="dns-account-secret" v-model="accountForm.secretKey" class="dns-control" name="secretKey" :type="revealSecretKey?'text':'password'" :required="!accountEdit" aria-describedby="dns-secret-help" autocomplete="new-password">
            <button type="button" class="dns-reveal" :aria-label="revealSecretKey?'隐藏密钥':'显示密钥'" :aria-pressed="revealSecretKey" @click="revealSecretKey=!revealSecretKey">{{ revealSecretKey?'隐藏':'显示' }}</button>
          </div>
          <p id="dns-secret-help" class="dns-help">{{ accountEdit?'留空保留现有密钥。':'仅保存在 Halo 服务端 Secret，不会回显。' }}</p>
        </div>
      </fieldset>
      <p v-if="accountError" role="alert" class="dns-error">{{accountError}}</p>
      <p class="dns-help">使用最小 DNS 权限的凭据。保存后会尝试读取托管域名，不会修改 DNS。</p>
    </form>
    <template #footer>
      <div class="dns-modal-footer">
        <VButton native-type="button" color="neutral" variant="outline" size="lg" :disabled="busy" @click="closeAccount">取消</VButton>
        <VButton form="dns-account-form" native-type="submit" color="primary" variant="solid" size="lg" class="dns-modal-primary" :disabled="busy" :aria-busy="busy">{{busy?'保存中…':'保存账户'}}</VButton>
      </div>
    </template>
  </VModal>
  <VModal v-if="showRecord" :visible="showRecord" :before-close="()=>!busy" @update:visible="value=>{if(!value) closeRecord()}" :title="editing?'编辑解析记录':'添加解析记录'" :width="recordModalWidth" :body-class="['dns-modal-body']">
    <form id="dns-record-form" class="dns-modal-form" @submit.prevent="saveRecord">
      <div class="dns-record-context">{{currentAccount?.name}} / {{currentZone?.name}}</div>
      <fieldset :disabled="busy" class="dns-modal-fields">
        <div class="dns-field">
          <label for="dns-record-type">解析类型 <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><select id="dns-record-type" v-model="recordForm.type" class="dns-control dns-select" name="recordType" :disabled="!!editing" required>
            <option v-for="type in currentProvider?.types??[]" :key="type" :value="type">{{type}}</option>
          </select></div>
        </div>
        <div class="dns-field">
          <label for="dns-record-name">主机记录 <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><input id="dns-record-name" v-model="recordForm.name" class="dns-control" name="host" type="text" aria-describedby="dns-record-host-help" required autocomplete="off"></div>
          <p id="dns-record-host-help" class="dns-help">@ 代表根域名，www 代表子域名，也可填写完整域名。</p>
        </div>
        <div class="dns-field">
          <label for="dns-record-values">记录值 <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><textarea v-if="currentProvider?.multipleValues" id="dns-record-values" v-model="recordForm.values" class="dns-control" name="recordValues" rows="3" aria-describedby="dns-record-values-help" required></textarea>
          <input v-else id="dns-record-values" v-model="recordForm.values" class="dns-control" name="recordValues" type="text" aria-describedby="dns-record-values-help" required autocomplete="off"></div>
          <p id="dns-record-values-help" class="dns-help">{{valueHelp}}{{currentProvider?.multipleValues?'；多个记录值每行一个。':''}}</p>
        </div>
        <label v-if="canProxy" class="dns-checkbox">
          <input v-model="recordForm.proxied" type="checkbox" name="proxied">
          <span>通过 {{ currentProvider?.label }} 代理（橙云）</span>
        </label>
        <div v-if="!recordForm.proxied" class="dns-field">
          <label for="dns-record-ttl">TTL（秒） <span aria-hidden="true">*</span></label>
          <div class="dns-control-frame"><input id="dns-record-ttl" v-model.number="recordForm.ttl" class="dns-control" name="ttl" type="number" min="1" max="86400" step="1" aria-describedby="dns-record-ttl-help" required></div>
          <p id="dns-record-ttl-help" class="dns-help">{{currentProvider?.proxy?'1 表示自动，其他 TTL 取决于账户套餐。':'1 至 86400 秒。'}}</p>
        </div>
        <p v-else class="dns-help">开启代理后 TTL 使用自动设置。</p>
        <div v-if="canComment" class="dns-field">
          <label for="dns-record-comment">备注</label>
          <div class="dns-control-frame"><input id="dns-record-comment" v-model="recordForm.comment" class="dns-control" name="comment" type="text" maxlength="100" autocomplete="off"></div>
        </div>
        <div v-else-if="editing?.comment" class="dns-field">
          <label for="dns-record-comment-readonly">备注（只读）</label>
          <div class="dns-control-frame"><input id="dns-record-comment-readonly" :value="editing.comment" class="dns-control" type="text" readonly></div>
          <p class="dns-help">该服务商暂不支持通过此插件修改备注。</p>
        </div>
      </fieldset>
      <p v-if="editing" class="dns-help">当前记录：{{editing.values.join('、')}}，TTL {{editing.ttl}}</p>
      <p v-if="recordError" role="alert" class="dns-error">{{recordError}}</p>
      <p class="dns-help">保存将直接修改服务商 DNS 记录，请核对域名和记录值。</p>
    </form>
    <template #footer>
      <div class="dns-modal-footer">
        <VButton native-type="button" color="neutral" variant="outline" size="lg" :disabled="busy" @click="closeRecord">取消</VButton>
        <VButton form="dns-record-form" native-type="submit" color="primary" variant="solid" size="lg" class="dns-modal-primary" :disabled="busy" :aria-busy="busy">{{busy?'提交中…':editing?'确认修改':'确认添加'}}</VButton>
      </div>
    </template>
  </VModal>
</template>
<style scoped>
@layer halo-plugins.halo-plugin-dns-manager {
.dns-wrap{padding:0;display:flex;flex-direction:column;gap:16px}
.dns-intro{display:flex;justify-content:space-between;align-items:center;gap:24px;background:var(--ui-color-primary-soft);color:var(--ui-color-primary-strong);border-radius:var(--ui-radius-xl);padding:22px 26px}
.dns-intro h1{font-size:24px;font-weight:650;margin:4px 0 8px}.dns-intro p{margin:0;opacity:.85}.dns-kicker{font-size:11px;font-weight:700;letter-spacing:.09em;text-transform:uppercase}
.dns-counts{display:flex;gap:24px;flex-shrink:0}.dns-counts div{display:flex;flex-direction:column;gap:2px;min-width:76px}.dns-counts strong{font-size:26px}.dns-counts span{font-size:12px;opacity:.8}
.dns-grid{display:grid;grid-template-columns:280px minmax(0,1fr);gap:16px;align-items:start}.dns-side,.dns-main{min-width:0;padding:16px}
.dns-panel-title{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}.dns-panel-title h2{font-size:15px;font-weight:650}
.dns-account{border:1px solid var(--ui-color-border);border-radius:var(--ui-radius-lg);padding:8px;margin-bottom:8px}.dns-account.selected,.dns-zone.selected{border-color:var(--ui-color-link);background:var(--ui-color-surface-selected)}
.dns-account-name{display:flex;gap:9px;text-align:left;align-items:center;width:100%;background:none;border:0;padding:0}.dns-account-name strong{display:block;overflow-wrap:anywhere}.dns-account-name small,.dns-table small{display:block;font-size:11px;color:var(--ui-color-foreground-muted);overflow-wrap:anywhere}.dns-provider-logo{display:grid;place-items:center;background:var(--ui-color-surface-fill);color:var(--ui-color-foreground);border-radius:var(--ui-radius-md);width:32px;height:32px;flex-shrink:0;font-weight:700;font-size:12px}.dns-provider-logo.cloudflare{background:var(--ui-color-warning-soft);color:var(--ui-color-warning-strong)}.dns-provider-logo.huaweicloud{background:var(--ui-color-danger-soft);color:var(--ui-color-danger-strong)}
.dns-mini{display:flex;justify-content:flex-end;gap:12px;font-size:12px;margin-top:6px}.dns-link,.dns-mini button,.dns-row-actions button{color:var(--ui-color-link);background:none;border:0;cursor:pointer}.dns-zones{margin-top:20px;border-top:1px solid var(--ui-color-border);padding-top:16px}.dns-zone{display:block;width:100%;text-align:left;background:none;border:1px solid transparent;border-radius:var(--ui-radius-lg);padding:8px 10px;margin-top:5px;overflow-wrap:anywhere}.dns-zone small{display:block;font-size:11px;color:var(--ui-color-foreground-muted)}
.dns-top{display:flex;justify-content:space-between;align-items:start;gap:12px;margin-bottom:18px}.dns-top h2{font-size:20px;font-weight:650;overflow-wrap:anywhere;margin:3px 0}.dns-actions{display:flex;gap:8px;flex-shrink:0}.dns-muted{font-size:12px;color:var(--ui-color-foreground-muted);line-height:1.5}.dns-filters{display:flex;gap:8px;align-items:center;margin-bottom:12px}.dns-input{border:0;padding:0 var(--ui-control-padding-x-lg);min-height:var(--ui-control-height-lg);background:transparent;color:var(--ui-color-foreground);min-width:0;width:100%;font-size:var(--ui-control-font-size-lg)}.dns-filters .dns-input-frame{flex:1;min-width:0}.dns-filters .dns-type-filter{flex:0 0 125px}.dns-filters span{white-space:nowrap}
.dns-table-scroll{overflow-x:auto}.dns-table{width:100%;border-collapse:collapse;font-size:13px;min-width:630px}.dns-table th{text-align:left;font-size:11px;text-transform:uppercase;color:var(--ui-color-foreground-muted);font-weight:600;padding:9px 8px;border-bottom:1px solid var(--ui-color-border)}.dns-table td{padding:12px 8px;border-bottom:1px solid var(--ui-color-border);vertical-align:top}.dns-dnsname{max-width:200px;overflow-wrap:anywhere;font-weight:500}.dns-values{max-width:260px;overflow-wrap:anywhere;white-space:pre-wrap}.dns-values div+div{margin-top:4px}.dns-orange{color:var(--ui-color-warning-strong);white-space:nowrap}.dns-gray{color:var(--ui-color-foreground-muted);white-space:nowrap}.dns-row-actions{display:flex;gap:8px;white-space:nowrap}.dns-row-actions .dns-danger{color:var(--ui-color-danger-strong)}.dns-empty{text-align:center}.dns-pagination{display:flex;justify-content:flex-end;gap:14px;margin:14px 0 8px;font-size:12px;align-items:center}.dns-pagination button{padding:5px 9px;border:1px solid var(--ui-color-border);border-radius:var(--ui-radius-sm);background:none}.dns-note{margin-top:12px}.dns-error{border:1px solid var(--ui-color-danger-soft);border-radius:var(--ui-radius-md);color:var(--ui-color-danger-strong);padding:10px;display:flex;justify-content:space-between;align-items:center;gap:8px;font-size:13px;margin:6px 0}.dns-record-context{padding:10px;background:var(--ui-color-surface-selected);border-radius:var(--ui-radius-md);margin-bottom:14px;font-size:13px}.dns-account button:disabled,.dns-zone:disabled,.dns-pagination button:disabled,.dns-row-actions button:disabled,.dns-link:disabled{opacity:.5;cursor:not-allowed}
@media(max-width:950px){.dns-grid{grid-template-columns:1fr}.dns-intro{align-items:flex-start;flex-direction:column}.dns-side{max-height:430px;overflow:auto}}@media(max-width:600px){.dns-wrap{padding:0}.dns-intro{padding:16px}.dns-counts{gap:12px}.dns-counts strong{font-size:20px}.dns-top{flex-direction:column}.dns-filters{flex-wrap:wrap}}

.dns-provider-logo.aliyun{background:var(--ui-color-warning-soft);color:var(--ui-color-warning-strong)}.dns-provider-logo.tencentcloud{background:var(--ui-color-info-soft);color:var(--ui-color-info-strong)}
.dns-modal-form{display:grid;gap:12px;margin:0;min-width:0}
.dns-modal-fields{display:grid;gap:13px;margin:0;padding:0;border:0;min-width:0}
.dns-field{display:grid;gap:5px;min-width:0}
.dns-field>label{font-size:13px;font-weight:550;line-height:1.45;color:inherit}
.dns-field>label>span{color:var(--ui-color-foreground-muted);font-weight:400}
.dns-control{box-sizing:border-box;display:block;width:100%;min-width:0;max-width:100%;min-height:var(--ui-control-height-lg);padding:0 var(--ui-control-padding-x-lg);border:0;background:transparent;color:var(--ui-color-foreground);font:inherit;font-size:var(--ui-control-font-size-lg);line-height:var(--ui-control-line-height-lg);outline:0}
.dns-control-frame,.dns-input-frame{box-sizing:border-box;min-width:0;width:100%;border:1px solid var(--ui-color-input);border-radius:var(--ui-radius-md);background:var(--ui-color-surface)}
.dns-control-frame:focus-within,.dns-input-frame:focus-within{border-color:var(--ui-color-ring);outline:2px solid color-mix(in srgb,var(--ui-color-ring) 30%,transparent);outline-offset:0}
.dns-control:focus,.dns-input:focus{outline:none}
.dns-control:disabled,.dns-control[readonly]{opacity:.76;cursor:default}
.dns-select{appearance:auto;cursor:pointer;padding-right:8px}
.dns-select option{color:var(--ui-color-foreground);background:var(--ui-color-surface)}
textarea.dns-control{resize:vertical;min-height:calc(2 * var(--ui-control-height-lg));padding-block:0.5rem}
.dns-help{font-size:12px;line-height:1.5;color:var(--ui-color-foreground-muted);margin:0;overflow-wrap:anywhere}
.dns-field-warning{font-weight:600}
.dns-password-field{position:relative;display:flex;min-width:0;align-items:center}
.dns-password-field>.dns-control{padding-right:55px}
.dns-reveal{position:absolute;right:5px;display:flex;align-items:center;justify-content:center;min-width:42px;min-height:28px;border:0;border-radius:var(--ui-radius-sm);background:transparent;color:var(--ui-color-foreground-muted);font:inherit;font-size:12px;line-height:1;cursor:pointer}
.dns-reveal:hover{background:var(--ui-color-surface-hover);color:var(--ui-color-foreground)}
.dns-checkbox{display:flex;gap:8px;align-items:center;cursor:pointer;font-size:13px;line-height:1.5}
.dns-checkbox input{width:16px;height:16px;accent-color:var(--ui-color-ring);flex-shrink:0;margin:0}
.dns-modal-form .dns-record-context{margin:0;background:var(--ui-color-surface-hover);color:var(--ui-color-foreground);overflow-wrap:anywhere}
.dns-modal-footer{width:100%;display:flex;flex-wrap:wrap;align-items:center;justify-content:flex-end;gap:8px}
.dns-reveal:disabled{opacity:.5;cursor:not-allowed}
.dns-reveal:focus-visible{outline:2px solid var(--ui-color-ring);outline-offset:2px}
@media(max-width:600px){.dns-modal-fields{gap:11px}.dns-control{font-size:var(--ui-control-font-size-xl);min-height:var(--ui-control-height-xl)}}
}
</style>
