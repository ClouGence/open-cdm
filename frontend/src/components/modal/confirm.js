import { shallowRef } from 'vue';

export const activeConfirm = shallowRef(null);

export function confirmAction(options) {
  if (activeConfirm.value) {
    options.onCancel?.();
    return;
  }
  activeConfirm.value = options;
}

export function confirmDelete(options) {
  confirmAction({ ...options, deletion: true });
}

export function finishConfirm(accepted) {
  const options = activeConfirm.value;
  if (!options) return;
  activeConfirm.value = null;
  return accepted ? options.onOk() : options.onCancel?.();
}
