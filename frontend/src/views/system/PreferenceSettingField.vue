<template>
  <div class="preference-setting-field">
    <i-switch
      v-if="field.widget === 'switch'"
      v-model="innerValue"
      :disabled="disabled"
      true-color="var(--primary-color)"
      role="switch"
      :aria-label="$t(field.labelKey)"
      :aria-checked="innerValue"
      :aria-disabled="disabled"
    />

    <Select
      v-else-if="field.widget === 'select'"
      v-model="innerValue"
      :element-id="field.key"
      :disabled="disabled"
      :clearable="Boolean(field.clearable)"
      :placeholder="field.placeholderKey ? $t(field.placeholderKey) : ''"
      transfer
    >
      <Option v-for="option in resolvedOptions" :key="option.value" :value="option.value">
        {{ option.label || (option.labelKey ? $t(option.labelKey) : option.value) }}
      </Option>
    </Select>

    <div v-else-if="field.widget === 'number'" class="preference-setting-field__number">
      <InputNumber
        v-model="innerValue"
        :element-id="field.key"
        :disabled="disabled"
        v-bind="field.deferRangeValidation ? {} : { min: field.min, max: field.max, precision: 0 }"
        :step="1"
        style="width: 100%"
      />
      <span v-if="field.unitKey" class="preference-setting-field__unit">{{ $t(field.unitKey) }}</span>
    </div>

    <Input
      v-else-if="field.widget === 'password'"
      v-model="innerValue"
      :element-id="field.key"
      type="password"
      autocomplete="new-password"
      :disabled="disabled"
      :placeholder="$t(secretConfigured ? 'yi-she-zhi-0' : 'wei-she-zhi')"
    />

    <Input
      v-else
      v-model="innerValue"
      :element-id="field.key"
      :disabled="disabled"
      :placeholder="field.placeholderKey ? $t(field.placeholderKey) : ''"
    />

    <div v-if="field.specialValueKey" class="preference-setting-field__special">
      {{ $t(field.specialValueKey, [field.specialValue]) }}
    </div>
  </div>
</template>

<script>
export default {
  name: 'PreferenceSettingField',
  props: {
    field: {
      type: Object,
      required: true
    },
    modelValue: {
      type: [String, Number, Boolean],
      default: null,
      required: false
    },
    options: {
      type: Array,
      default: null
    },
    disabled: Boolean,
    secretConfigured: Boolean
  },
  emits: ['update:modelValue'],
  computed: {
    resolvedOptions() {
      return Array.isArray(this.options) ? this.options : this.field.options || [];
    },
    innerValue: {
      get() {
        return this.modelValue;
      },
      set(value) {
        this.$emit('update:modelValue', value);
      }
    }
  }
};
</script>

<style lang="less" scoped>
.preference-setting-field {
  width: 100%;
}

.preference-setting-field__number {
  display: flex;
  align-items: center;
  gap: 12px;
}

.preference-setting-field__unit {
  flex: 0 0 52px;
  color: var(--text-secondary);
  font-size: 13px;
}

.preference-setting-field__special {
  margin-top: 6px;
  color: var(--text-tertiary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
