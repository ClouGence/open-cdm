import Preference from '@/views/system/Preference.vue';
import { getPreferenceTabFields } from '@/views/system/preferenceConfig';

const fields = getPreferenceTabFields('approval').filter((field) => field.key.startsWith('dataRollback'));

async function loadPreferences(pluginAvailable) {
  const config = Object.fromEntries(fields.map(({ key }) => [key, { pluginAvailable, needCreated: true }]));
  const vm = {
    ...Preference.data.call({ $route: { query: { tab: 'approval' } } }),
    ...Preference.methods,
    canEdit: true,
    $nextTick: jest.fn(),
    $refs: { preferenceForm: { validate: () => true } },
    $Message: { success: jest.fn() },
    $t: (key) => key,
    $store: { dispatch: jest.fn() },
    $services: {
      dmAiEngineListOptions: jest.fn(),
      rdpUserConfigGetUserSpecifiedConfs: ({ data }) => ({
        success: true,
        data: Object.fromEntries(data.configNames.map((key) => [key, config[key]]))
      }),
      rdpUserConfigUpsertUserConfigs: jest.fn(({ data }) => {
        Object.entries(data.needCreateConfigs).forEach(([key, configValue]) => {
          config[key] = { pluginAvailable, configValue };
        });
        return { success: true };
      })
    }
  };
  for (const key of ['activeState', 'activeSections', 'activeFields', 'activeDirty']) {
    Object.defineProperty(vm, key, { get: Preference.computed[key] });
  }
  await vm.loadTab(vm.activeTab);
  return vm;
}

it('disables all rollback settings when the plugin is missing', async () => {
  const vm = await loadPreferences(false);
  expect(fields).toHaveLength(3);
  expect(fields.every((field) => vm.isFieldDisabled(field))).toBe(true);
});

it('saves the ticket rollback policy and reloads typed values', async () => {
  const vm = await loadPreferences(true);
  const values = vm.activeState.draftValues;
  expect(values).toMatchObject({ dataRollbackEnabled: false, dataRollbackMaxPayloadMb: 500, dataRollbackTtlHours: 168 });
  expect(fields.map((field) => vm.isFieldDisabled(field))).toEqual([false, true, true]);
  Object.assign(values, { dataRollbackEnabled: true, dataRollbackMaxPayloadMb: 200, dataRollbackTtlHours: 72 });
  await vm.saveActiveTab();
  expect(vm.$services.rdpUserConfigUpsertUserConfigs).toHaveBeenCalledWith({
    data: { updateConfigs: {}, needCreateConfigs: { dataRollbackEnabled: 'true', dataRollbackMaxPayloadMb: '200', dataRollbackTtlHours: '72' } }
  });
  expect(vm.activeState.draftValues).toEqual(values);
  expect(vm.activeDirty).toBe(false);
});

it('keeps rollback settings available when the Online DDL section is toggled', async () => {
  const vm = await loadPreferences(true);
  expect(vm.activeFields.some((field) => field.key === 'onlineDdlChunkSize')).toBe(false);
  vm.globalSetting = { features: { FUNC_ONLINE_DDL_SUPPORT: true } };
  expect(vm.activeFields.some((field) => field.key === 'onlineDdlChunkSize')).toBe(true);
  expect(vm.activeFields).toEqual(expect.arrayContaining(fields));
});
