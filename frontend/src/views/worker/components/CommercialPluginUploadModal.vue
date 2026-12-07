<template>
  <CCModal
    :model-value="modelValue"
    :title="$t('console-plugin.upload-modal-title')"
    width="520px"
    @update:modelValue="handleVisibility"
    @on-cancel="handleVisibility(false)"
  >
    <div class="plugin-upload-modal">
      <p>{{ $t('console-plugin.upload-staged-hint') }}</p>
      <label class="plugin-upload-drop" :class="{ 'is-disabled': submitting }" @dragover.prevent @drop.prevent="handleDrop">
        <input ref="fileInputRef" type="file" accept=".jar" :disabled="submitting" @change="handleFileChange" />
        <Icon type="ios-cloud-upload-outline" size="36" class="plugin-upload-drop__icon" />
        <span class="plugin-upload-drop__text">
          {{ selectedFile ? $t('console-plugin.reselect-file') : $t('console-plugin.select-jar-file') }}
        </span>
      </label>

      <div v-if="selectedFile" class="plugin-upload-selected">
        <span class="plugin-upload-selected__name">{{ selectedFile.name }}</span>
      </div>
    </div>

    <template #footer>
      <Button :disabled="submitting" @click="handleVisibility(false)">{{ $t('guan-bi') }}</Button>
      <Button type="primary" :loading="submitting" :disabled="!selectedFile" @click="handleSubmit">
        {{ $t('console-plugin.upload-btn') }}
      </Button>
    </template>
  </CCModal>
</template>

<script>
export default {
  name: 'CommercialPluginUploadModal',
  props: {
    modelValue: {
      type: Boolean,
      required: true
    }
  },
  emits: ['update:modelValue', 'refresh'],
  data() {
    return {
      selectedFile: null,
      submitting: false
    };
  },
  watch: {
    modelValue(visible) {
      if (visible) {
        this.clearFileInput();
      }
    }
  },
  methods: {
    clearFileInput() {
      this.selectedFile = null;
      if (this.$refs.fileInputRef) {
        this.$refs.fileInputRef.value = '';
      }
    },
    handleVisibility(visible) {
      if (visible || !this.submitting) {
        this.$emit('update:modelValue', visible);
      }
    },
    handleFileChange(event) {
      this.applySelectedFile(event.target.files[0]);
    },
    handleDrop(event) {
      this.applySelectedFile(event.dataTransfer.files[0]);
    },
    applySelectedFile(file) {
      if (this.submitting || !file) {
        return;
      }
      if (!file.name.toLowerCase().endsWith('.jar')) {
        this.$Message.error(this.$t('console-plugin.only-jar-supported'));
        this.clearFileInput();
        return;
      }
      if (file.size <= 0) {
        this.$Message.error(this.$t('console-plugin.empty-file-error'));
        this.clearFileInput();
        return;
      }
      this.selectedFile = file;
    },
    async handleSubmit() {
      const formData = new FormData();
      formData.append('file', this.selectedFile);

      this.submitting = true;
      try {
        const res = await this.$services.dmConsolePluginUpload({
          data: formData,
          headers: { 'Content-Type': 'multipart/form-data' }
        });
        if (res.success) {
          this.$Message.success(this.$t('console-plugin.upload-success'));
          this.$emit('refresh');
          this.$emit('update:modelValue', false);
        }
      } finally {
        this.submitting = false;
      }
    }
  }
};
</script>

<style lang="less" scoped>
.plugin-upload-modal {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.plugin-upload-drop {
  position: relative;
  min-height: 148px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 20px;
  border: 1px dashed var(--border-primary, #d9d9d9);
  border-radius: 8px;
  background: var(--bg-secondary);
  cursor: pointer;
  transition:
    border-color 0.2s ease,
    background-color 0.2s ease;

  &:hover:not(.is-disabled) {
    border-color: var(--primary-color);
  }

  &.is-disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  input {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    opacity: 0;
    pointer-events: none;
  }

  &__icon {
    color: var(--primary-color);
  }

  &__text {
    color: var(--text-primary);
    font-size: 13px;
  }
}

.plugin-upload-selected {
  display: flex;
  align-items: center;
  padding: 8px 12px;
  border-radius: 6px;
  background: var(--bg-secondary);
  font-size: 13px;

  &__name {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    color: var(--text-primary);
  }
}
</style>
