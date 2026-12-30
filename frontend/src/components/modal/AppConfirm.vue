<template>
  <ActionConfirmModal
    v-if="dialog"
    :title="dialog.title"
    :target="dialog.target"
    :content="dialog.content"
    :deletion="dialog.deletion"
    :ok-text="dialog.okText"
    :cancel-text="dialog.cancelText"
    @confirm="accept"
    @cancel="cancel"
  />
</template>

<script setup>
import { onBeforeUnmount, watch } from 'vue';
import { useRoute } from 'vue-router';
import ActionConfirmModal from './ActionConfirmModal';
import { activeConfirm as dialog, finishConfirm } from './confirm';

const route = useRoute();
const accept = () => finishConfirm(true);
const cancel = () => finishConfirm(false);

watch(() => route.fullPath, cancel);
onBeforeUnmount(cancel);
</script>
