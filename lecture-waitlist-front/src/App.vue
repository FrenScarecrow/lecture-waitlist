<template>
  <div class="app">
    <header class="app-header">
      <h1>讲座报名与候补系统</h1>
    </header>
    <main class="app-main">
      <router-view />
    </main>
  </div>
</template>

<script setup lang="ts">
</script>

<style scoped>
.app-header {
  padding: 16px 24px;
  border-bottom: 1px solid #e5e7eb;
}
.app-header h1 {
  margin: 0;
  font-size: 20px;
}
.app-main {
  padding: 24px;
}
</style>
