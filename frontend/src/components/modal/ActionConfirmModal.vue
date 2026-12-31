<template>
  <CCModal
    :model-value="true"
    :title="title || $t(deletion ? 'que-ren-shan-chu' : 'que-ren')"
    :closable="!loading"
    :keyboard="!loading"
    @on-cancel="cancel"
  >
    <div class="confirm-message">
      <strong v-if="target">{{ target }}</strong>
      <div v-if="content">{{ content }}</div>
    </div>
    <slot />
    <template #footer>
      <Button :disabled="loading" @click="cancel">{{ cancelText || $t('qu-xiao') }}</Button>
      <Button :type="deletion ? 'error' : 'primary'" :loading="loading" @click="confirm">
        {{ okText || $t(deletion ? 'shan-chu' : 'que-ding') }}
      </Button>
    </template>
  </CCModal>
</template>

<script setup>
const props = defineProps({
  title: String,
  content: String,
  target: [String, Number],
  deletion: Boolean,
  okText: String,
  cancelText: String,
  loading: Boolean
});
const emit = defineEmits(['confirm', 'cancel']);

function confirm() {
  if (!props.loading) emit('confirm');
}

function cancel() {
  if (!props.loading) emit('cancel');
}
</script>

<style scoped>
.confirm-message {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
