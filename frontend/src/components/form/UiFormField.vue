<template>
  <FormItem v-if="field.type === 'EnvironmentSelect'" :label="fieldLabel" :required="fieldRequired" prop="envId" :error="fieldError">
    <environment-select-field :model-value="dataSourceForm.envId" :env-list="envList" @change="updateEnvironment" />
  </FormItem>
  <FormItem
    v-else-if="field.type === 'ClusterSelect' && showQueryConfig"
    :label="fieldLabel"
    :required="fieldRequired"
    prop="queryClusterId"
    :error="fieldError"
  >
    <cluster-select-field
      :model-value="dataSourceForm.queryClusterId"
      :cluster-list="clusterList"
      :current-cluster="currentQueryCluster"
      @change="updateCluster"
    />
  </FormItem>
  <FormItem
    v-else-if="field.type === 'DriverSelection' && hasDriverFamilies"
    class="driver-selection-form-item"
    :label="fieldLabel"
    :required="fieldRequired"
  >
    <driver-selection-field
      :data-source-type="dataSourceForm.type"
      :driver-family-map="driverFamilyMap"
      :query-cluster-id="dataSourceForm.queryClusterId"
      :require-cluster="showQueryConfig"
      :current-query-cluster="currentQueryCluster"
      :current-step="currentStep"
      v-model:driverFamily="dataSourceForm.driverFamily"
      v-model:driverVersion="dataSourceForm.driverVersion"
      v-model:driverValue="dataSourceForm.driver"
      @update:driverFamily="updateDriverFamily"
      @update:driverVersion="updateDriverVersion"
      @update:driverReady="$emit('update:driverReady', $event)"
    />
  </FormItem>
  <FormItem v-else-if="field.type === 'NetworkAddress'" :label="fieldLabel" :required="fieldRequired" :error="''">
    <div :class="{ 'ui-form-field-with-help': descriptionAsPopover }">
      <network-address-field
        :model-value="networkAddressValue"
        :field="field"
        :required="fieldRequired"
        :disabled="isFieldDisabled(field)"
        :address-resolver="addressResolver"
        :resolver-context="dataSourceForm"
        :errors="networkAddressErrors"
        @update:modelValue="updateNetworkAddress"
      />
      <Poptip v-if="descriptionAsPopover" trigger="click" placement="top" transfer popper-class="description-popup ui-form-field-help-popover">
        <button type="button" class="ui-form-field-help" :aria-label="fieldLabel + ' ' + $t('shuo-ming')">
          <Icon type="ios-help-circle-outline" :size="18" />
        </button>
        <template #content>
          <div v-html="field.descI18N"></div>
        </template>
      </Poptip>
      <span v-else-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
    </div>
  </FormItem>
  <FormItem v-else-if="field.type === 'MaxComputeEndpoint'" :label="fieldLabel" :required="fieldRequired" :error="fieldError">
    <max-compute-endpoint-field :field="field" :form="form" :data-source-form="dataSourceForm" :disabled="isFieldDisabled(field)" />
    <span v-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
  </FormItem>
  <FormItem
    v-else-if="field.type === 'Options' || field.type === 'MultipleOptions'"
    :label="fieldLabel"
    :required="fieldRequired"
    :error="fieldError"
  >
    <div :class="{ 'ui-form-field-with-help': descriptionAsPopover }">
      <options-field :field="field" :form="form" :disabled="isFieldDisabled(field)" />
      <Poptip v-if="descriptionAsPopover" trigger="click" placement="top" transfer popper-class="description-popup ui-form-field-help-popover">
        <button type="button" class="ui-form-field-help" :aria-label="fieldLabel + ' ' + $t('shuo-ming')">
          <Icon type="ios-help-circle-outline" :size="18" />
        </button>
        <template #content>
          <div v-html="field.descI18N"></div>
        </template>
      </Poptip>
      <span v-else-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
    </div>
  </FormItem>
  <FormItem v-else-if="field.type === 'TransactionControl'" :label="fieldLabel" :required="fieldRequired" :error="fieldError">
    <transaction-control-field :field="field" :form="form" :disabled="isFieldDisabled(field)" />
    <span v-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
  </FormItem>
  <FormItem v-else-if="field.type === 'SshTunnel'" :label="fieldLabel" :required="fieldRequired" :error="fieldError">
    <ssh-tunnel-field :field="field" :form="form" :cluster-id="dataSourceForm.queryClusterId" :disabled="isFieldDisabled(field)" />
    <span v-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
  </FormItem>
  <FormItem
    v-else-if="field.type === 'CertificateInput'"
    :label="fieldLabel"
    :class="{ 'ivu-form-item-required': fieldRequired }"
    :error="fieldError"
  >
    <certificate-input-field :field="field" :form="form" :disabled="isFieldDisabled(field)" />
    <span v-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
  </FormItem>
  <FormItem v-else-if="field.type === 'Check'" :label="fieldLabel" :required="fieldRequired" :error="fieldError">
    <check-field :field="field" :form="form" :disabled="isFieldDisabled(field)" />
  </FormItem>
  <FormItem v-else-if="field.type === 'TextArea'" :label="fieldLabel" :required="fieldRequired" :error="fieldError">
    <text-area-field :field="field" :form="form" :disabled="isFieldDisabled(field)" />
    <span v-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
  </FormItem>
  <FormItem v-else-if="field.type === 'Input' || field.type === 'Password'" :label="fieldLabel" :required="fieldRequired" :error="fieldError">
    <div :class="{ 'ui-form-field-with-help': descriptionAsPopover }">
      <input-field :field="field" :form="form" :disabled="isFieldDisabled(field)" />
      <Poptip v-if="descriptionAsPopover" trigger="click" placement="top" transfer popper-class="description-popup ui-form-field-help-popover">
        <button type="button" class="ui-form-field-help" :aria-label="fieldLabel + ' ' + $t('shuo-ming')">
          <Icon type="ios-help-circle-outline" :size="18" />
        </button>
        <template #content>
          <div v-html="field.descI18N"></div>
        </template>
      </Poptip>
      <span v-else-if="field.descI18N" class="ui-form-field-desc" v-html="field.descI18N"></span>
    </div>
  </FormItem>
</template>
<script>
import CheckField from './Check/CheckField.vue';
import CertificateInputField from './CertificateInput/CertificateInputField.vue';
import ClusterSelectField from './ClusterSelect/ClusterSelectField.vue';
import DriverSelectionField from './DriverSelection/DriverSelectionField.vue';
import EnvironmentSelectField from './EnvironmentSelect/EnvironmentSelectField.vue';
import InputField from './Input/InputField.vue';
import MaxComputeEndpointField from './MaxComputeEndpoint/MaxComputeEndpointField.vue';
import NetworkAddressField from './NetworkAddress/NetworkAddressField.vue';
import OptionsField from './Options/OptionsField.vue';
import SshTunnelField from './SshTunnel/SshTunnelField.vue';
import TextAreaField from './TextArea/TextAreaField.vue';
import TransactionControlField from './TransactionControl/TransactionControlField.vue';

export default {
  name: 'UiFormField',
  components: {
    CheckField,
    CertificateInputField,
    ClusterSelectField,
    DriverSelectionField,
    EnvironmentSelectField,
    InputField,
    MaxComputeEndpointField,
    NetworkAddressField,
    OptionsField,
    SshTunnelField,
    TextAreaField,
    TransactionControlField
  },
  props: {
    field: {
      type: Object,
      required: true
    },
    form: {
      type: Object,
      required: true
    },
    fieldError: {
      type: String,
      default: ''
    },
    fieldErrors: {
      type: Object,
      default: () => ({})
    },
    dataSourceForm: {
      type: Object,
      required: true
    },
    driverFamilyMap: {
      type: Object,
      default: () => ({})
    },
    currentQueryCluster: {
      type: Object,
      default: () => ({})
    },
    envList: {
      type: Array,
      default: () => []
    },
    clusterList: {
      type: Array,
      default: () => []
    },
    showQueryConfig: {
      type: Boolean,
      default: false
    },
    currentStep: {
      type: Number,
      default: 0
    },
    addressResolver: {
      type: Function,
      default: null
    }
  },
  computed: {
    descriptionAsPopover() {
      return this.field.props?.descriptionAsPopover === true && !!this.field.descI18N;
    },
    fieldLabel() {
      const label = this.field.titleI18N || this.field.field;
      const labelMap = {
        '启用 Schema': '指定 Schema',
        启用Schema: '指定 Schema',
        'Enable Schema': 'Specify Schema'
      };
      return labelMap[label] || label;
    },
    fieldRequired() {
      return this.isRequiredField(this.field) || (this.field.type === 'NetworkAddress' && (this.field.children || []).some(this.isRequiredField));
    },
    hasDriverFamilies() {
      return !!(this.driverFamilyMap[this.dataSourceForm.type] || []).length;
    },
    networkAddressValue() {
      const value = this.dataSourceForm.hostList?.[0] || {};
      return {
        ...value,
        host: this.formValueOrDefault('address', value.host ?? this.form[this.field.field] ?? ''),
        port: this.formValueOrDefault('port', value.port ?? '')
      };
    },
    networkAddressErrors() {
      return {
        address: this.fieldErrors[`${this.field.field}.address`] || this.fieldError || '',
        port: this.fieldErrors[`${this.field.field}.port`] || ''
      };
    }
  },
  emits: ['update:driverReady', 'envChange', 'clusterChange'],
  methods: {
    isRequiredField(field) {
      return field?.require === true || field?.required === true || field?.valueRequire === true || field?.type === 'CertificateInput';
    },
    isFieldDisabled(field) {
      return field.readOnly || field.addReadOnly;
    },
    updateEnvironment(value) {
      this.dataSourceForm.envId = value;
      this.$emit('envChange', value);
    },
    updateCluster(value) {
      this.dataSourceForm.queryClusterId = value;
      this.$emit('clusterChange', value);
    },
    updateDriverFamily(value) {
      this.form.driverFamily = value || '';
    },
    updateDriverVersion(value) {
      this.form.driverVersion = value || '';
    },
    formValueOrDefault(fieldName, defaultValue) {
      if (Object.prototype.hasOwnProperty.call(this.form, fieldName)) {
        return this.form[fieldName] ?? '';
      }
      return defaultValue || '';
    },
    updateNetworkAddress(value) {
      const hostList = Array.isArray(this.dataSourceForm.hostList) ? [...this.dataSourceForm.hostList] : [];
      hostList[0] = {
        type: 'public',
        display: true,
        ...(hostList[0] || {}),
        ...value
      };
      this.dataSourceForm.hostList = hostList;
      this.dataSourceForm.address = value.host || '';
      this.dataSourceForm.host = value.value || '';
      this.dataSourceForm.port = value.port || '';
      this.dataSourceForm.resolvedHost = value.value || '';
      this.form.address = value.host || '';
      this.form[this.field.field] = value.value || '';
      this.form.port = value.port || '';
    }
  }
};
</script>

<style lang="less" scoped>
.driver-selection-form-item {
  margin-bottom: 24px;
}

.ui-form-field-with-help {
  display: flex;
  align-items: center;
  gap: 8px;

  > :first-child {
    flex: 0 1 var(--datasource-form-control-width, 280px);
    min-width: 0;
  }

  > :deep(.ivu-poptip) {
    flex: none;
  }
}

:global(.ui-form-field-help-popover .ivu-poptip-body-content) {
  text-align: left;
}

:global(.ui-form-field-help-popover ul) {
  margin: 0;
  padding-left: 16px;
  list-style: disc;
}

:global(.ui-form-field-help-popover li + li) {
  margin-top: 8px;
}

.ui-form-field-help {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}

.ui-form-field-desc {
  margin-left: 12px;
  color: #808695;
  white-space: nowrap;
}
</style>
