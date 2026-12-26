import { test } from 'node:test'
import assert from 'node:assert/strict'
import type { Account, DnsRecord, Provider } from '../api'
import { defaultRecordType, initialRegion, providerAbbreviation, recordComment, siteOptions, supportsComment } from '../form-model.ts'

const provider = (id: string, extras: Partial<Provider> = {}): Provider => ({
  id, label: id, proxy: false, multipleValues: false, types: ['A', 'AAAA', 'CNAME'],
  accessKeyLabel: 'Access Key ID', secretLabel: 'Secret Key', regionDefault: '',
  ...extras,
})
const account = (region: string): Account => ({ id: 'example', name: 'example', provider: 'huaweicloud', region })
const record: DnsRecord = {
  id: 'id', name: '@', type: 'A', ttl: 300, values: ['192.0.2.10'], proxied: null,
  status: '', comment: 'Existing note', line: '', editable: true, revision: 'revision',
}
test('Huawei has only the two fixed public DNS sites and a new account defaults to China', () => {
  const hw = provider('huaweicloud', { regionDefault: 'cn-north-4' })
  assert.deepEqual(siteOptions(hw).map(o => o.value), ['cn-north-4', 'ap-southeast-3'])
  assert.equal(initialRegion(hw), 'cn-north-4')
  assert.equal(initialRegion(hw, account('ap-southeast-3')), 'ap-southeast-3')
  assert.equal(initialRegion(hw, account('cn-east-3')), '')
  assert.equal(initialRegion(hw, account('')), '')
})
test('providers without regions never carry a stale Huawei region', () => {
  for (const id of ['cloudflare', 'aliyun', 'tencentcloud']) {
    const p = provider(id)
    assert.deepEqual(siteOptions(p), [])
    assert.equal(initialRegion(p, account('cn-north-4')), '')
  }
})
test('new record type uses supported capability, preferring A', () => {
  assert.equal(defaultRecordType(provider('cloudflare')), 'A')
  assert.equal(defaultRecordType(provider('custom', { types: ['MX', 'TXT'] })), 'MX')
  assert.equal(defaultRecordType(undefined), '')
})
test('providers lacking comment support retain the existing note but create empty notes', () => {
  const noComment = provider('aliyun', { supportsComment: false })
  assert.equal(supportsComment(noComment), false)
  assert.equal(recordComment(noComment, 'changed', record), 'Existing note')
  assert.equal(recordComment(noComment, 'changed', null), '')
  assert.equal(recordComment(provider('cloudflare'), 'changed', record), 'changed')
  assert.equal(recordComment(provider('tencentcloud', { supportsComment: true }), 'changed', record), 'changed')
})
test('provider badges distinguish all four providers and have a future-provider fallback', () => {
  assert.deepEqual(['cloudflare', 'huaweicloud', 'aliyun', 'tencentcloud', 'another'].map(providerAbbreviation), ['CF', 'HW', 'AL', 'TC', 'AN'])
})

test('future providers can describe their own region choices via metadata', () => {
  const custom = provider('custom', {
    regionDefault: 'west',
    regionOptions: [{value: 'east', label: '东区'}, {value: 'west', label: '西区'}],
  })
  assert.deepEqual(siteOptions(custom), custom.regionOptions)
  assert.equal(initialRegion(custom), 'west')
  assert.equal(initialRegion(custom, account('east')), 'east')
  assert.equal(initialRegion(custom, account('wrong')), '')
  assert.deepEqual(siteOptions(provider('custom', {regionDefault:'east', regionOptions:[]})), [])
})
