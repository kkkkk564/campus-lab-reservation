<template>
  <div class="auth-flow">
    <div class="auth-card" :class="{ 'login-card': login, 'register-card': !login, 'is-shake': shake }">
      <slot />
    </div>
  </div>
</template>

<script setup>
defineProps({
  login: { type: Boolean, default: false },
  scroll: { type: Boolean, default: false },
  shake: { type: Boolean, default: false }
})
</script>
