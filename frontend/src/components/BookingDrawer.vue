<template>
  <el-drawer v-model="visible" :title="waiting?'加入候补':'预约实验室'" size="480px" append-to-body
    :close-on-click-modal="!sending" :close-on-press-escape="!sending" :show-close="!sending" @closed="emit('close')">
    <div class="book-target">
      <div class="inline"><el-icon><OfficeBuilding/></el-icon><b>{{ lab.name }}</b></div>
      <span>{{ lab.building }} {{ lab.room }} · 最多 {{ lab.capacity }} 人</span>
    </div>
    <el-form label-position="top" :disabled="sending" @submit.prevent="submit">
      <div class="when-fields">
        <el-form-item label="预约日期">
          <el-date-picker v-model="date" value-format="YYYY-MM-DD" :disabled-date="disabledDate" :clearable="false" style="width:100%"/>
        </el-form-item>
        <el-form-item label="预约时段">
          <el-select v-model="start" :disabled="reading" placeholder="选择时段">
            <el-option v-for="s in choices" :key="s.start" :label="s.start+' – '+s.end+(s.mine?' · 我的预约':s.busy?' · 候补':'')" :value="s.start" :disabled="s.disabled || s.mine"/>
          </el-select>
        </el-form-item>
      </div>
      <p v-if="waiting" class="wait-hint">时段已占用。释放后按顺序自动递补，递补成功后需管理员审批。</p>
      <p v-else-if="!reading && !choice" class="wait-hint">请选择仍未开始的开放时段。</p>
      <el-form-item label="预约标题" required>
        <el-input v-model="form.title" placeholder="例如：数据结构课程实验" maxlength="100" show-word-limit/>
      </el-form-item>
      <el-form-item label="用途说明">
        <el-input v-model="form.purpose" type="textarea" :rows="2" maxlength="500" placeholder="实验内容、所需设备等（选填）"/>
      </el-form-item>
      <el-form-item label="使用人数" required>
        <div class="inline">
          <el-input-number v-model="form.headcount" :min="1" :step="1" step-strictly aria-label="使用人数"/>
          <span class="minor" :class="{over:tooMany}">{{ tooMany ? '超出容量 '+(form.headcount-lab.capacity)+' 人' : '容量 '+lab.capacity+' 人' }}</span>
        </div>
      </el-form-item>
      <el-form-item label="导师同意书" required>
        <el-upload drag action="#" :show-file-list="false" :auto-upload="false" accept=".pdf,.jpg,.png,.jpeg,.gif,.webp,.bmp,.doc,.docx"
          :on-change="chooseFile" :limit="1" :on-exceed="files=>chooseFile({raw:files[0]})" ref="uploader">
          <el-icon :size="27" color="#0b57d0"><UploadFilled/></el-icon>
          <div>{{ file?'更换文件':'点击上传或拖拽文件到此处' }}</div>
          <small>图片、PDF 或 Word · 最大 10 MB</small>
        </el-upload>
      </el-form-item>
      <div v-if="file">
        <div class="inline preview-toggle">
          <button class="soft-link" type="button" @click="preview=!preview">{{ preview?'收起预览':'查看附件' }}</button>
          <button class="soft-link" type="button" :disabled="sending" @click="clearFile">移除</button>
        </div>
        <ConsentPreview v-if="preview" :file="file" :name="file.name"/>
        <span v-else class="minor">{{ file.name }}</span>
      </div>
    </el-form>
    <template #footer>
      <el-button :disabled="sending" @click="visible=false">取消</el-button>
      <el-button type="primary" :disabled="reading || !choice || tooMany" :loading="sending" @click="submit">
        {{ waiting ? '加入候补' : '提交预约' }}
      </el-button>
    </template>
  </el-drawer>
</template>
<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../store/auth'
import api from '../api'
import ConsentPreview from './ConsentPreview.vue'

const props = defineProps({ target:{type:Object,required:true} })
const emit = defineEmits(['close','success','refresh'])
const { lab, today, lastDate, slots, slot } = props.target
const visible = ref(true)
const date = ref(props.target.date)
const start = ref(slot.start)
const form = reactive({title:'',purpose:'',headcount:1})
const file = ref(null)
const uploader = ref()
const preview = ref(false)
const sending = ref(false)
const reading = ref(false)
const rows = ref([])
const loaded = ref(false)
const tooMany = computed(() => form.headcount > lab.capacity)
const auth = useAuthStore()
const choices = computed(() => slots.map(s => ({
  ...s,
  mine: rows.value.some(r => r.userId===auth.user?.id && r.startTime < s.end && r.endTime > s.start),
  disabled: s.start < lab.openTime || s.end > lab.closeTime || new Date(date.value+'T'+s.start)<=new Date(),
  busy: loaded.value ? rows.value.some(r => r.startTime < s.end && r.endTime > s.start)
    : s.start===slot.start && props.target.waitlist
})))
const choice = computed(() => choices.value.find(s => s.start===start.value && !s.disabled && !s.mine))
const waiting = computed(() => !!choice.value?.busy)
let version=0
let uploaded
function disabledDate(d) {
  return d < new Date(today+'T00:00:00') || d > new Date(lastDate+'T23:59:59')
}
async function syncDay() {
  const current = ++version
  reading.value=true
  try {
    const result = await api.labTimetable(lab.id,date.value)
    if (current!==version) return
    rows.value=result
    loaded.value=true
    if (!choice.value) start.value=''
  } catch {
    if (current===version) start.value=''
  } finally {
    if (current===version) reading.value=false
  }
}
watch(date, syncDay, {immediate:true})
function clearFile() {
  uploader.value?.clearFiles()
  file.value=null
  uploaded=null
}
function chooseFile({raw}) {
  uploader.value?.clearFiles()
  if (!/\.(jpe?g|png|gif|bmp|webp|docx?|pdf)$/i.test(raw.name)) return ElMessage.warning('请上传图片、Word 或 PDF')
  if (!raw.size || raw.size>10485760) return ElMessage.warning('文件不能为空，大小上限为 10 MB')
  if (raw.name.length>200) return ElMessage.warning('文件名请控制在 200 个字符以内')
  file.value=raw
  uploaded=null
  preview.value=true
}
async function submit() {
  if (reading.value || sending.value || !choice.value) return
  if (!form.title.trim()) return ElMessage.warning('请填写预约标题')
  if (!form.headcount || tooMany.value) return ElMessage.warning('请检查使用人数')
  if (!file.value) return ElMessage.warning('请上传导师同意书')
  const send = waiting.value ? api.joinWaitlist : api.createReservation
  sending.value=true
  try {
    uploaded ||= await api.uploadAttachment(file.value)
    const result=await send({
      labId:lab.id, date:date.value, startTime:choice.value.start, endTime:choice.value.end,
      title:form.title.trim(), purpose:form.purpose.trim(), headcount:form.headcount,
      attachmentKey:uploaded.key, attachmentName:uploaded.name
    })
    emit('success',result)
  } catch (error) {
    if (/重新上传|已过期/.test(error.message)) uploaded=null
    await syncDay()
    emit('refresh')
  } finally {
    sending.value=false
  }
}
</script>
<style scoped>
.book-target {background:#eaf2ff;padding:16px 18px;color:#0842a0;border-radius:16px;margin-bottom:18px}
.book-target .inline {font-size:17px;margin-bottom:5px}
.book-target span {font-size:13px}
.when-fields {display:grid;grid-template-columns:1fr 1.2fr;gap:13px}
.when-fields>* {min-width:0}
.wait-hint {color:#6637a6;background:#f3edfe;margin:0 0 14px;padding:12px;border-radius:12px;line-height:1.65}
.over {color:#b3261e}
.el-form :deep(.el-form-item__label) {margin-bottom:6px;font-weight:500}
.el-form :deep(.el-form-item__content) {display:block;min-width:0}
.el-form :deep(.el-upload-dragger) {border-radius:13px;background:#f8faff;padding:14px 7px;line-height:1.6;border-color:#b9cee9}
.el-form :deep(.el-upload-dragger:hover){border-color:var(--blue);background:#edf4ff}
.el-form small {color:#5f6368}
.preview-toggle {justify-content:space-between;margin-bottom:9px}
@media(max-width:440px){.when-fields {grid-template-columns:1fr;gap:0}}
</style>
