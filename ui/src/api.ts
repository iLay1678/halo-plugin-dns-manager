import { axiosInstance } from '@halo-dev/api-client'
export type Provider = {
  id: string; label: string; multipleValues: boolean; proxy: boolean; types: string[];
  accessKeyLabel: string; secretLabel: string; regionDefault: string; supportsComment?: boolean; regionOptions?: {value: string; label: string}[]
}
export type Account = { id: string; name: string; provider: string; region: string }
export type AccountInput = { name: string; provider: string; region: string; accessKey: string; secretKey: string }
export type Zone = { id: string; name: string; status: string }
export type DnsRecord = {
  id: string; name: string; type: string; ttl: number; values: string[]; proxied: boolean | null;
  status: string; comment: string; line: string; editable: boolean; revision: string
}
export type RecordInput = {
  name: string; type: string; ttl: number; values: string[]; proxied: boolean; comment: string;
  revision?: string
}
const base = '/apis/console.api.dns-manager.ilay.top/v1alpha1'
const accountPath = (id: string) => base + '/accounts/' + encodeURIComponent(id)
const recordPath = (id: string, zone: string) => accountPath(id) + '/zones/' + encodeURIComponent(zone) + '/records'
export const api = {
  providers: async () => (await axiosInstance.get<Provider[]>(base + '/providers')).data,
  accounts: async () => (await axiosInstance.get<Account[]>(base + '/accounts')).data,
  addAccount: async (input: AccountInput) => (await axiosInstance.post<Account>(base + '/accounts', input)).data,
  updateAccount: async (id: string, input: AccountInput) => (await axiosInstance.put<Account>(accountPath(id), input)).data,
  deleteAccount: async (id: string) => { await axiosInstance.delete(accountPath(id)) },
  zones: async (id: string) => (await axiosInstance.get<Zone[]>(accountPath(id) + '/zones')).data,
  records: async (id: string, zone: string) => (await axiosInstance.get<DnsRecord[]>(recordPath(id, zone))).data,
  addRecord: async (id: string, zone: string, input: RecordInput) => (await axiosInstance.post<DnsRecord>(recordPath(id, zone), input)).data,
  updateRecord: async (id: string, zone: string, record: string, input: RecordInput) =>
    (await axiosInstance.put<DnsRecord>(recordPath(id, zone) + '/' + encodeURIComponent(record), input)).data,
  deleteRecord: async (id: string, zone: string, record: string, revision: string) => {
    await axiosInstance.post(recordPath(id, zone) + '/' + encodeURIComponent(record) + '/delete', { revision })
  },
}
export function message(error: unknown): string {
  const e = error as { response?: { data?: { message?: unknown }; status?: number } }
  // Never print raw Axios error objects/config (may include credential request).
  if (typeof e?.response?.data?.message === 'string') return e.response.data.message
  if (e?.response?.status === 403) return '没有 DNS 管理权限'
  return '操作未完成，请刷新确认实际状态后再重试。'
}
