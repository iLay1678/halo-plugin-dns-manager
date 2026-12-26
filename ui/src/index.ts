import { definePlugin } from '@halo-dev/ui-shared'
import { defineComponent, h, markRaw } from 'vue'
const globe = defineComponent({
  render: () => h('svg', { viewBox: '0 0 24 24', width: 20, height: 20, fill: 'none', stroke: 'currentColor', 'stroke-width': 1.8 },
    [h('circle', { cx: 12, cy: 12, r: 9.5 }), h('ellipse', { cx: 12, cy: 12, rx: 4, ry: 9.5 }), h('path', { d: 'M2.5 12h19M4.5 7.5h15M4.5 16.5h15' })]),
})
export default definePlugin({
  components: {},
  routes: [{
    parentName: 'Root',
    route: {
      path: '/dns-manager',
      name: 'DnsManager',
      component: () => import('./DnsView.vue'),
      meta: {
        title: 'DNS 管理',
        searchable: true,
        permissions: ['plugin:halo-plugin-dns-manager:manage'],
        menu: { name: 'DNS 管理', group: 'system', icon: markRaw(globe), priority: 46 },
      },
    },
  }],
  extensionPoints: {},
})
