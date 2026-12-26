import type { Account, DnsRecord, Provider } from './api'

type SelectOption = { value: string; label: string }

export function siteOptions(provider: Provider | undefined): SelectOption[] {
  if (provider?.regionOptions) return [...provider.regionOptions]
  if (provider?.id === 'huaweicloud') {
    return [
      { value: 'cn-north-4', label: '中国站（北京四）' },
      { value: 'ap-southeast-3', label: '国际站（新加坡）' },
    ]
  }
  const region = provider?.regionDefault
  return region ? [{ value: region, label: region }] : []
}

export function initialRegion(provider: Provider | undefined, account?: Account | null): string {
  const options = siteOptions(provider)
  if (!options.length) return ''
  if (account) {
    // Do not silently send an existing account's credentials to another site.
    return options.some(o => o.value === account.region) ? account.region : ''
  }
  return options.find(o => o.value === provider?.regionDefault)?.value ?? options[0]?.value ?? ''
}

export function providerAbbreviation(id: string): string {
  return ({ cloudflare: 'CF', huaweicloud: 'HW', aliyun: 'AL', tencentcloud: 'TC' } as Record<string, string>)[id] ?? id.slice(0, 2).toUpperCase()
}

export function defaultRecordType(provider: Provider | undefined): string {
  return provider?.types.includes('A') ? 'A' : (provider?.types[0] ?? '')
}

export function supportsComment(provider: Provider | undefined): boolean {
  return provider?.supportsComment !== false
}

export function recordComment(provider: Provider | undefined, value: string, prior: DnsRecord | null): string {
  return supportsComment(provider) ? value : (prior?.comment ?? '')
}
