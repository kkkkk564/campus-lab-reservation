<template>
  <div class="consent" v-loading="loading">
    <div class="file-line">
      <el-icon><Document/></el-icon><span>{{ name }}</span>
      <a v-if="url" :href="url" :download="name" aria-label="下载同意书" title="下载同意书"><el-icon><Download/></el-icon></a>
    </div>
    <div v-if="failed" class="minor">同意书读取失败，请重新打开申请。</div>
    <template v-else-if="url">
      <img v-if="image" :src="url" alt="同意书预览"/>
      <iframe v-else-if="pdf" :src="url" title="导师同意书预览"/>
      <p v-else class="minor">下载文件后可使用 Word 查看。</p>
    </template>
  </div>
</template>
<script setup>
import { computed, ref, watch } from 'vue'
import api from '../api'
const props = defineProps({ name:String, id:Number, file:File })
const url = ref('')
const failed = ref(false)
const loading = ref(false)
const image = computed(() => /\.(jpe?g|png|webp|bmp|gif)$/i.test(props.name))
const pdf = computed(() => /\.pdf$/i.test(props.name))
watch(() => [props.id, props.file, props.name], async (_, previous, cleanup) => {
  let active = true
  let link
  cleanup(() => {
    active = false
    if (link) URL.revokeObjectURL(link)
  })
  failed.value = false
  url.value = ''
  if (!props.id && !props.file) return
  loading.value = true
  try {
    const file = props.file || await api.reservationAttachment(props.id)
    if (!active) return
    const type = pdf.value ? 'application/pdf' : image.value ? file.type : 'application/octet-stream'
    link = URL.createObjectURL(file.slice(0, file.size, type))
    url.value = link
  } catch {
    if (active) failed.value = true
  } finally {
    if (active) loading.value = false
  }
}, { immediate:true })
</script>
<style scoped>
.consent {background:#f5f8fd;padding:13px;border-radius:15px;min-width:0}
.file-line {display:flex;align-items:center;gap:9px;min-width:0}
.file-line span {white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.file-line .el-icon {font-size:19px;color:var(--blue)}
.file-line a {margin-left:auto;display:flex;align-items:center;padding:6px}
.consent img,.consent iframe {margin-top:10px;width:100%;border:0;border-radius:9px;display:block;object-fit:contain}
.consent img {max-height:38vh}
.consent iframe {height:clamp(230px,34vh,475px)}
</style>
