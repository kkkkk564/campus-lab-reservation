import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import api from '../api'

// 取消、递补和审批可能来自另一个登录会话。仅在页面可见时静默同步。
export function useReservationList(scope) {
  const admin = scope === 'all'
  const status = ref(admin ? 'PENDING' : '')
  const keyword = ref('')
  const date = ref('')
  const reservationId = ref()
  const upcoming = ref(null)
  const page = ref(1)
  const size = 10
  const list = ref([])
  const total = ref(0)
  const pendingCount = ref(0)
  const loading = ref(false)
  let version = 0
  let fetching = false
  let timer

  async function loadList(silent = false) {
    const request = ++version
    fetching = true
    loading.value = !silent
    const params = {
      scope, status: status.value || undefined, page: page.value, size,
      keyword: keyword.value.trim() || undefined, date: date.value || undefined, reservationId: reservationId.value
    }
    try {
      const requests = [api.reservations(params, { silent })]
      const countNeeded = admin && (params.status !== 'PENDING' || params.keyword || params.date || params.reservationId)
      if (countNeeded) {
        requests.push(api.reservations({ scope, status:'PENDING', page:1, size:1 }, { silent }))
      }
      if (!admin) requests.push(api.reservations({ scope, view:'upcoming', page:1, size:1 }, { silent }))
      const [res, extra] = await Promise.all(requests)
      if (request !== version) return
      const lastPage = Math.max(1, Math.ceil(res.total / size))
      if (page.value > lastPage) {
        page.value = lastPage
        return loadList(silent)
      }
      list.value = res.items
      total.value = res.total
      if (admin) pendingCount.value = (extra || res).total
      else upcoming.value = extra.items[0] || null
    } catch {
      // 手动请求由拦截器提示，后台刷新失败时保留现有数据。
    } finally {
      if (request === version) {
        fetching = false
        loading.value = false
      }
    }
  }

  function sync() {
    if (!document.hidden && !fetching) loadList(true)
  }

  function onPageChange(value) {
    page.value = value
    loadList()
  }

  let debounce
  function resetPage() {
    clearTimeout(debounce)
    onPageChange(1)
  }
  watch([status, date, reservationId], resetPage)
  watch(keyword, () => {
    clearTimeout(debounce)
    debounce = setTimeout(resetPage, 250)
  })
  onMounted(() => {
    loadList()
    timer = window.setInterval(sync, 10000)
    document.addEventListener('visibilitychange', sync)
  })
  onBeforeUnmount(() => {
    clearTimeout(debounce)
    ++version
    window.clearInterval(timer)
    document.removeEventListener('visibilitychange', sync)
  })

  return { status, date, keyword, reservationId, upcoming, list, total, page, size, loading, pendingCount, loadList: () => loadList(), onPageChange }
}
