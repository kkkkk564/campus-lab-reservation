<template>
  <router-view v-slot="{ Component, route }">
    <transition name="route-in" mode="out-in">
      <div :key="route.matched[0]?.path" class="route-host"><component :is="Component" /></div>
    </transition>
  </router-view>
</template>

<style>
.route-in-enter-active { transition: opacity .18s ease, transform .18s ease }
.route-in-enter-from { opacity:0; transform:translateY(5px) }
</style>
