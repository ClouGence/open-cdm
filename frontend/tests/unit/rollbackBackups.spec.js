import { createApp, h } from 'vue';
import { createMemoryHistory, createRouter, RouterView } from 'vue-router';
import appRouter from '@/router';
import { buildSidebarMenu } from '@/utils/buildSidebarMenu';
import TicketDetail from '@/views/ticket/ticketDetail.vue';
import RollbackBackups from '@/views/ticket/RollbackBackups.vue';

jest.mock('@vueuse/core', () => ({ useMediaQuery: () => false }));
jest.mock('@/utils', () => ({ formatTime: jest.fn(), isCk: jest.fn(), isMongoDB: jest.fn() }));
jest.mock('@/const', () => ({ TICKET_PROCESS_STATUS: { FINISH: 'FINISH' } }));
jest.mock('@/mixins/copyMixin', () => ({}));
jest.mock('@/i18n', () => ({ global: { t: (key) => key } }));
jest.mock('@/components/editor/ReadOnlyEditor', () => ({}));
jest.mock('@/views/system/UserCenter', () => ({}));
jest.mock('@/views/system/Preference', () => ({}));
jest.mock('@/views/ticket', () => ({}));
jest.mock('@/router/system', () => []);
jest.mock('@/store', () => ({}));

const read = 'RDP_WORKER_ORDER_READ';
const request = 'RDP_WORKER_ORDER_REQUEST';

const ready = { ticketId: 10, id: 1, status: 'COMMITTED', canDownload: true, canCreateRollbackTicket: true };

function backupMenu(options) {
  const { groups } = buildSidebarMenu({ myCatLog: [], myAuth: [read], ...options });
  return groups.find((group) => group.key === 'data-access')?.children.find((item) => item.key === '/data-access/backups');
}

function finishedTicket(dmTicketRollbackDetail) {
  return {
    ...TicketDetail.methods,
    ticketAutoRefreshActive: true,
    ticketDetail: { ticketStatus: 'FINISHED' },
    ticketId: 10,
    rollbackRequestId: 0,
    rollbackDetailFailures: 0,
    rollbackBackup: {},
    $services: { dmTicketRollbackDetail }
  };
}

it('limits Online DDL to execution tickets even when the plugin is available', () => {
  const vm = {
    ticketDetail: { approBiz: 'DM_QUERY', dataSourceType: 'MySQL' },
    globalSetting: { features: { FUNC_ONLINE_DDL_SUPPORT: true } },
    confirmInfo: { autoExecConfig: {} }
  };
  const available = TicketDetail.computed.onlineDdlAvailable;
  expect(available.call(vm)).toBe(true);
  expect(available.call({ ...vm, isImportTicket: true })).toBe(false);
  expect(available.call({ ...vm, isExportTicket: true })).toBe(false);
  vm.confirmInfo.autoExecConfig.enableRollbackBackup = true;
  expect(available.call(vm)).toBe(false);
});

describe('Ticket detail navigation', () => {
  const flush = () => new Promise((resolve) => setTimeout(resolve, 0));
  const baseInfo = (id) => ({ success: true, data: { id: Number(id), approBiz: 'DM_CHANGE', ticketProcessVOList: [], canExecute: true } });
  let app;
  let router;
  let services;
  let page;

  beforeEach(async () => {
    services = {
      rdpTicketQueryTicketBaseInfo: jest.fn(async ({ data }) => baseInfo(data.ticketId)),
      dmTicketQueryQueryTicketDetail: jest.fn().mockResolvedValue({ success: true, data: {} }),
      dmTicketRollbackDetail: jest.fn(async ({ data }) => ({ success: true, data: { pluginAvailable: true, ticketId: data.ticketId } })),
      dmTicketPreviewApprovalSql: jest.fn(async ({ data }) => ({ success: true, data: { content: `SQL-${data.ticketId}` } })),
      dmTicketConfirm: jest.fn().mockResolvedValue({ success: false })
    };
    const route = appRouter.getRoutes().find((item) => item.name === 'Ticket/id');
    const component = {
      ...TicketDetail,
      render() {
        page = this;
        return h('div');
      }
    };
    router = createRouter({ history: createMemoryHistory(), routes: [{ path: route.path, props: route.props.default, component }] });
    app = createApp(RouterView);
    app.config.globalProperties.$services = services;
    app.config.globalProperties.$t = (key) => key;
    app.config.globalProperties.$store = { state: { userInfo: {} } };
    await router.push('/ticket/10');
    app.use(router);
  });

  afterEach(() => app.unmount());

  it('uses the current ticket backup capability for automatic execution', async () => {
    app.mount(document.createElement('div'));
    await flush();
    const detail = { pluginAvailable: true, enabled: true, supported: true };
    services.dmTicketRollbackDetail.mockResolvedValue({ success: true, data: detail });
    await page.queryRollbackBackupDetail();
    expect(page.showRollbackBackup).toBe(true);
    page.confirmInfo.autoExecConfig.autoExecType = 'MANUAL_EXEC';
    expect(page.showRollbackBackup).toBe(false);
    page.confirmInfo.autoExecConfig.autoExecType = 'IMMEDIATE';
    for (const field of ['supported', 'enabled', 'pluginAvailable']) {
      services.dmTicketRollbackDetail.mockResolvedValueOnce({ success: true, data: { ...detail, [field]: false } });
      await page.queryRollbackBackupDetail();
      expect(page.showRollbackBackup).toBe(false);
    }
  });

  it('isolates execution settings and retries a failed SQL preview on the new ticket', async () => {
    app.mount(document.createElement('div'));
    await flush();
    page.handleRollbackBackupToggle(true);
    expect(page.ticketSqlContent).toBe('SQL-10');
    services.dmTicketPreviewApprovalSql.mockResolvedValueOnce({ success: false });
    await router.push('/ticket/11');
    await flush();
    expect(page.ticketSqlContent).toBe('');
    expect(page.ticketSqlContentInitialized).toBe(false);
    expect(page.confirmInfo.autoExecConfig.enableRollbackBackup).toBe(false);
    await page.getTicketDetail('refresh');
    expect(page.ticketSqlContent).toBe('SQL-11');
    await page.handleConfirmTicket();
    expect(services.dmTicketConfirm.mock.calls[0][0].data.ticketId).toBe('11');
    page.confirmInfo.autoExecConfig.autoExecType = 'MANUAL_EXEC';
    await page.handleConfirmTicket();
    expect(services.dmTicketConfirm.mock.calls[1][0].data).toMatchObject({ ticketId: '11', autoExecConfig: { execTime: null } });
    page.confirmInfo.ticketId = '10';
    await page.handleConfirmTicket();
    expect(services.dmTicketConfirm).toHaveBeenCalledTimes(2);
  });

  it('keeps edits on same-ticket refresh and ignores a refresh completed after navigation', async () => {
    app.mount(document.createElement('div'));
    await flush();
    page.handleRollbackBackupToggle(true);
    await page.getTicketDetail('auto');
    expect(page.confirmInfo.autoExecConfig.enableRollbackBackup).toBe(true);

    let finish;
    const pending = new Promise((resolve) => {
      finish = resolve;
    });
    services.dmTicketRollbackDetail.mockReturnValueOnce(pending);
    const refresh = page.getTicketDetail('auto');
    await flush();
    await router.push('/ticket/11');
    await flush();
    finish({ success: true, data: { pluginAvailable: true, ticketId: '10', status: 'CAPTURE_FAILED' } });
    await refresh;
    expect(page.ticketDetail.id).toBe(11);
    expect(page.rollbackBackup.ticketId).toBe('11');
    expect(page.confirmInfo.ticketId).toBe('11');
  });

  it.each([
    ['rdpTicketQueryTicketBaseInfo', baseInfo(10)],
    ['dmTicketRollbackDetail', { success: true, data: { pluginAvailable: true, ticketId: '10' } }],
    ['dmTicketPreviewApprovalSql', { success: true, data: { content: 'SQL-10' } }]
  ])('isolates late %s responses and stops the previous timers', async (service, result) => {
    let finish;
    const pending = new Promise((resolve) => {
      finish = resolve;
    });
    services[service].mockReturnValueOnce(pending);
    app.mount(document.createElement('div'));
    await flush();
    const previous = page;
    await router.push('/ticket/11');
    await flush();
    finish(result);
    await flush();
    expect(page.ticketDetail.id).toBe(11);
    expect(page.rollbackBackup.ticketId).toBe('11');
    expect(page.ticketSqlContent).toBe('SQL-11');
    expect(previous.durationTimer).toBeNull();
    expect(previous.ticketAutoRefreshTimer).toBeNull();
  });
});

describe('Rollback backup management', () => {
  it.each([
    [{ 'data-rollback': true, kafka: false }, [read], true],
    [{ 'data-rollback': false, kafka: true }, [read], false],
    [{ kafka: true }, [read], false],
    [undefined, [read], false],
    [{ 'data-rollback': true }, [], false]
  ])('checks the rollback plugin and read access for both the menu and page (%j, %j)', (pluginAvailability, myAuth, expected) => {
    const menu = backupMenu({ pluginAvailability, myAuth });
    expect(menu?.href).toBe(expected ? '/#/data-access/backups' : undefined);
    expect(RollbackBackups.computed.available.call({ dmGlobalSetting: { pluginAvailability }, myAuth })).toBe(expected);
  });

  it('hides the backup menu in desktop mode', () => {
    expect(backupMenu({ pluginAvailability: { 'data-rollback': true }, isDesktop: true })).toBeUndefined();
  });

  it('sends only the applied keyword and pagination when listing backups', () => {
    const dmTicketRollbackList = jest.fn().mockResolvedValue({ success: true, data: { records: [], total: 0 } });
    const page = { ...RollbackBackups.data(), ...RollbackBackups.methods, pageNum: 3, $services: { dmTicketRollbackList } };
    page.keyword = '  T10  ';
    page.search();
    expect(dmTicketRollbackList).toHaveBeenCalledWith({ data: { keyword: 'T10', page: { pageNum: 1, pageSize: 20 } } });
    page.keyword = 'draft';
    page.changePage(2);
    expect(dmTicketRollbackList).toHaveBeenLastCalledWith({ data: { keyword: 'T10', page: { pageNum: 2, pageSize: 20 } } });
    page.clearKeyword();
    expect(dmTicketRollbackList).toHaveBeenLastCalledWith({ data: { keyword: '', page: { pageNum: 1, pageSize: 20 } } });
  });

  it('confirms the exact backup, prevents duplicate deletion and refreshes the current page', async () => {
    const row = { ...ready, ticketBizId: 'T10', canDelete: true };
    const page = {
      ...RollbackBackups.data(),
      available: true,
      myAuth: [read],
      rows: [row],
      pageNum: 2,
      $t: (key, args) => args || key,
      ...RollbackBackups.methods,
      $Message: { success: jest.fn() },
      $services: { dmTicketRollbackDelete: jest.fn().mockResolvedValue({ success: true }) },
      load: jest.fn()
    };
    page.confirmDelete(row);
    expect(page.deleteTarget).toBeNull();
    page.myAuth.push(request);
    page.confirmDelete({ ...row, status: 'DELETED' });
    page.confirmDelete({ ...row, canDelete: false });
    expect(page.deleteTarget).toBeNull();
    page.confirmDelete({ ...row, id: 2 });
    expect(page.deleteTarget.id).toBe(2);
    page.closeDelete();
    expect(page.deleteTarget).toBeNull();
    page.confirmDelete(row);
    expect(page.deleteTarget).toBe(row);
    expect(page.$services.dmTicketRollbackDelete).not.toHaveBeenCalled();
    await Promise.all([page.deleteBackup(), page.deleteBackup()]);
    expect(page.deleteTarget).toBeNull();
    expect(page.$services.dmTicketRollbackDelete).toHaveBeenCalledTimes(1);
    expect(page.$services.dmTicketRollbackDelete).toHaveBeenCalledWith({ data: { ticketId: 10, backupId: 1 } });
    expect(page.pageNum).toBe(2);
    expect(page.load).toHaveBeenCalledTimes(1);
    expect(page.deletingId).toBeNull();
  });

  it('downloads the selected SQL file only for a committed backup', () => {
    const open = jest.spyOn(window, 'open').mockImplementation(() => null);
    try {
      RollbackBackups.methods.download({ ...ready, status: 'EXPIRED' });
      RollbackBackups.methods.download({ ...ready, canDownload: false });
      RollbackBackups.methods.download(ready);
      expect(open).toHaveBeenCalledTimes(1);
      expect(open).toHaveBeenCalledWith(
        expect.stringContaining('/api/entry/approval/rollback/download?ticketId=10&backupId=1'),
        '_blank',
        'noopener'
      );
    } finally {
      open.mockRestore();
    }
  });

  it('distinguishes an empty list, a filtered list and a failed request in the table', () => {
    const context = { $t: (key) => key, appliedKeyword: '', failed: false };
    const emptyText = () => RollbackBackups.computed.emptyText.call(context);
    expect(emptyText()).toBeUndefined();
    context.appliedKeyword = 'ticket';
    expect(emptyText()).toBe('backup-management.noResults');
    context.failed = true;
    expect(emptyText()).toBe('backup-management.failed');
  });

  it('keeps the selected backup when two previews for one ticket arrive out of order', async () => {
    let resolveFirst;
    const first = new Promise((resolve) => {
      resolveFirst = resolve;
    });
    const dmTicketRollbackPreview = jest
      .fn()
      .mockReturnValueOnce(first)
      .mockResolvedValueOnce({ success: true, data: { content: 'second' } });
    const page = { ...RollbackBackups.data(), $services: { dmTicketRollbackPreview } };
    const pending = RollbackBackups.methods.preview.call(page, ready);
    await RollbackBackups.methods.preview.call(page, { ...ready, id: 2 });
    resolveFirst({ success: true, data: { content: 'first' } });
    await pending;
    expect(dmTicketRollbackPreview).toHaveBeenLastCalledWith({ data: { ticketId: 10, backupId: 2 } });
    expect(page.selected.id).toBe(2);
    expect(page.sql).toBe('second');
  });

  it.each(['COMMIT_PENDING', 'COMMITTED_PENDING', 'CAPTURE_FAILED', 'NO_CHANGES', 'UNKNOWN', 'EXPIRED', 'DELETED'])(
    'blocks SQL retry and rollback actions for %s even if the server flags are stale',
    async (status) => {
      const backup = { ...ready, status };
      const page = { rollbackBackup: backup, selected: backup, myAuth: [read, request] };
      expect(RollbackBackups.computed.canCreate.call(page)).toBeFalsy();
      await RollbackBackups.methods.preview.call(page, backup);
      page.rollbackStatus = TicketDetail.computed.rollbackStatus.call(page);
      page.sqlRetryBlocked = TicketDetail.computed.sqlRetryBlocked.call(page);
      expect(page.sqlRetryBlocked).toBe(true);
      await TicketDetail.methods.handleRetryAutoExecJob.call(page);
      await TicketDetail.methods.handleConfirmTicket.call(page);
    }
  );

  it('refreshes only the pending backup after the ticket finishes and stops polling once it is ready', async () => {
    const page = finishedTicket(jest.fn().mockResolvedValue({ success: true, data: { ...ready, pluginAvailable: true } }));
    page.rollbackBackup = { status: 'COMMITTED_PENDING' };
    await page.refreshTicketAutomatically();
    expect(page.rollbackBackup.status).toBe('COMMITTED');
    expect(page.ticketAutoRefreshTimer).toBeNull();
  });

  it.each([false, true])('retries a failed initial lookup and resumes only pending captures (pending=%s)', async (pending) => {
    const dmTicketRollbackDetail = jest
      .fn()
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ success: true, data: pending ? { status: 'COMMITTED_PENDING', pluginAvailable: true } : {} })
      .mockResolvedValueOnce({ success: true, data: { ...ready, pluginAvailable: true } });
    const page = finishedTicket(dmTicketRollbackDetail);
    await page.queryRollbackBackupDetail();
    page.scheduleTicketAutoRefresh();
    expect(page.ticketAutoRefreshTimer).toBeTruthy();
    window.clearTimeout(page.ticketAutoRefreshTimer);
    await page.refreshTicketAutomatically();
    expect(page.rollbackDetailFailures).toBe(0);
    if (pending) {
      expect(page.ticketAutoRefreshTimer).toBeTruthy();
      window.clearTimeout(page.ticketAutoRefreshTimer);
      await page.refreshTicketAutomatically();
      expect(page.rollbackBackup.status).toBe('COMMITTED');
    }
    expect(page.ticketAutoRefreshTimer).toBeNull();
    expect(dmTicketRollbackDetail).toHaveBeenCalledTimes(pending ? 3 : 2);
  });

  it('stops after two retries when the backup detail remains unavailable', async () => {
    const dmTicketRollbackDetail = jest.fn().mockResolvedValue({ success: false });
    const page = finishedTicket(dmTicketRollbackDetail);
    for (let attempt = 1; attempt <= 3; attempt++) {
      await page.refreshTicketAutomatically();
      expect(Boolean(page.ticketAutoRefreshTimer)).toBe(attempt < 3);
      window.clearTimeout(page.ticketAutoRefreshTimer);
    }
    expect(page.rollbackBackup).toEqual({});
    expect(dmTicketRollbackDetail).toHaveBeenCalledTimes(3);
  });

  it('keeps polling a scheduled retry through recovery without extending the deadline', async () => {
    const pending = { status: 'COMMITTED_PENDING', pluginAvailable: true };
    const failed = { status: 'CAPTURE_FAILED', pluginAvailable: true, captureRetryScheduled: true, errorMessage: 'offline' };
    const dmTicketRollbackDetail = jest
      .fn()
      .mockResolvedValueOnce({ success: true, data: failed })
      .mockResolvedValueOnce({ success: true, data: pending })
      .mockResolvedValueOnce({ success: true, data: { ...ready, pluginAvailable: true } });
    const page = finishedTicket(dmTicketRollbackDetail);
    page.rollbackBackup = pending;
    page.rollbackRefreshDeadline = Date.now() + 60000;
    const deadline = page.rollbackRefreshDeadline;
    for (const expected of [failed, pending]) {
      await page.refreshTicketAutomatically();
      expect(page.rollbackBackup).toEqual(expected);
      expect(page.rollbackRefreshDeadline).toBe(deadline);
      expect(page.ticketAutoRefreshTimer).not.toBeNull();
      window.clearTimeout(page.ticketAutoRefreshTimer);
    }
    await page.refreshTicketAutomatically();
    expect(page.rollbackBackup.status).toBe('COMMITTED');
    expect(page.rollbackBackup.errorMessage).toBeUndefined();
    expect(page.ticketAutoRefreshTimer).toBeNull();
  });

  it('stops refreshing when a failed capture has no more scheduled retries', () => {
    const page = {
      ...TicketDetail.methods,
      ticketAutoRefreshActive: true,
      ticketDetail: { ticketStatus: 'FINISHED' },
      rollbackBackup: { status: 'CAPTURE_FAILED', captureRetryScheduled: true }
    };
    TicketDetail.watch.rollbackBackup.call(page, page.rollbackBackup);
    expect(page.ticketAutoRefreshTimer).not.toBeNull();
    page.rollbackBackup = { status: 'CAPTURE_FAILED', captureRetryScheduled: false };
    TicketDetail.watch.rollbackBackup.call(page, page.rollbackBackup);
    expect(page.ticketAutoRefreshTimer).toBeNull();
    expect(page.rollbackRefreshDeadline).toBeNull();
  });

  it('stops polling a stalled backup without allowing the original SQL to run again', () => {
    const page = {
      ...TicketDetail.methods,
      ticketAutoRefreshActive: true,
      ticketDetail: { ticketStatus: 'FINISHED' },
      rollbackBackup: { status: 'COMMITTED_PENDING' }
    };
    page.scheduleTicketAutoRefresh();
    expect(page.ticketAutoRefreshTimer).not.toBeNull();
    page.rollbackRefreshDeadline = Date.now() - 1;
    page.scheduleTicketAutoRefresh();
    expect(page.ticketAutoRefreshTimer).toBeNull();
    expect(page.rollbackRefreshTimedOut).toBe(true);
    page.rollbackStatus = TicketDetail.computed.rollbackStatus.call(page);
    expect(TicketDetail.computed.sqlRetryBlocked.call(page)).toBe(true);
    page.rollbackBackup.status = 'COMMITTED';
    page.scheduleTicketAutoRefresh();
    expect(page.rollbackRefreshTimedOut).toBe(false);
    expect(page.rollbackRefreshDeadline).toBeNull();
  });

  it.each(['COMMITTED', 'NO_CHANGES', 'EXPIRED', 'DELETED', 'CAPTURE_FAILED', 'COMMIT_PENDING', 'UNKNOWN'])(
    'blocks duplicate execution for %s without showing alert notices on the source ticket',
    (status) => {
      const rollbackStatus = TicketDetail.computed.rollbackStatus.call({ rollbackBackup: { ...ready, status, rollbackTicketId: 22 } });
      expect(rollbackStatus.notice).toBeUndefined();
      expect(TicketDetail.computed.sqlRetryBlocked.call({ rollbackStatus })).toBe(true);
    }
  );

  it('links to backup management from the ticket header when a backup record exists', () => {
    const context = {
      ticketId: 10,
      ticketDetail: { bizId: 'ticket-10' },
      rollbackBackup: { id: 8, status: 'CAPTURE_FAILED', ticketBizId: 'ticket-10' },
      $t: (key, args) => (args ? `${key}:${args.join(',')}` : key)
    };
    expect(TicketDetail.computed.hasLinkedBackup.call(context)).toBe(true);
    expect(TicketDetail.computed.linkedBackupText.call(context)).toBe('data-rollback.backup-file-link:8');
    expect(TicketDetail.computed.linkedBackupRoute.call(context)).toEqual({
      path: '/data-access/backups',
      query: { keyword: 'ticket-10' }
    });
    expect(TicketDetail.computed.hasLinkedBackup.call({ ...context, rollbackBackup: { status: 'NO_CHANGES' } })).toBe(false);
    expect(TicketDetail.computed.hasLinkedBackup.call({ ...context, rollbackBackup: {} })).toBe(false);
  });

  it('initializes keyword filter from route query and opens capture error details in backup management', () => {
    const state = RollbackBackups.data.call({ $route: { query: { keyword: '  ticket-10  ' } } });
    expect(state.keyword).toBe('ticket-10');
    expect(state.appliedKeyword).toBe('ticket-10');
    const page = { ...state, ...RollbackBackups.methods };
    page.openError({ id: 8, errorMessage: '' });
    expect(page.errorTarget).toBeNull();
    const failedRow = { id: 8, ticketBizId: 'ticket-10', errorMessage: 'Missing generate method' };
    page.openError(failedRow);
    expect(page.errorTarget).toBe(failedRow);
    page.closeError();
    expect(page.errorTarget).toBeNull();
  });

  it('retries a failed capture only with request access and reloads the backup list', async () => {
    const failedRow = { id: 8, ticketId: 10, ticketBizId: 'ticket-10', status: 'CAPTURE_FAILED', canRetry: true, errorMessage: 'boom' };
    const page = {
      ...RollbackBackups.data(),
      available: true,
      myAuth: [read],
      $t: (key) => key,
      ...RollbackBackups.methods,
      $Message: { success: jest.fn() },
      $services: { dmTicketRollbackRetry: jest.fn().mockResolvedValue({ success: true }) },
      load: jest.fn().mockResolvedValue()
    };
    expect(page.canRetryCapture(failedRow)).toBe(false);
    await page.retryCapture(failedRow);
    expect(page.$services.dmTicketRollbackRetry).not.toHaveBeenCalled();

    page.myAuth.push(request);
    expect(page.canRetryCapture({ ...failedRow, canRetry: false })).toBe(false);
    expect(page.canRetryCapture({ ...failedRow, status: 'PREPARING' })).toBe(false);
    expect(page.canRetryCapture(failedRow)).toBe(true);

    await Promise.all([page.retryCapture(failedRow), page.retryCapture(failedRow)]);
    expect(page.$services.dmTicketRollbackRetry).toHaveBeenCalledTimes(1);
    expect(page.$services.dmTicketRollbackRetry).toHaveBeenCalledWith({ data: { ticketId: 10, backupId: 8 } });
    expect(page.$Message.success).toHaveBeenCalledWith('backup-management.retrySubmitted');
    expect(page.load).toHaveBeenCalledTimes(1);
    expect(page.retryingId).toBeNull();
  });

  it('offers ticket creation only for an eligible backup with request access and no linked ticket', () => {
    const selected = ready;
    const canCreate = RollbackBackups.computed.canCreate;
    expect(canCreate.call({ selected, myAuth: [read] })).toBeFalsy();
    expect(canCreate.call({ selected, myAuth: [read, request] })).toBe(true);
    expect(canCreate.call({ selected: { ...selected, rollbackTicketId: 3 }, myAuth: [read, request] })).toBeFalsy();
    expect(canCreate.call({ selected: { ...ready, canCreateRollbackTicket: false }, myAuth: [read, request] })).toBeFalsy();
  });
});
