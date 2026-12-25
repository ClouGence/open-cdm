export const rollbackStatuses = {
  COMMIT_PENDING: { blockRetry: true, notice: 'data-rollback.commit-pending' },
  COMMITTED_PENDING: { blockRetry: true },
  COMMITTED: { blockRetry: true },
  CAPTURE_FAILED: { blockRetry: true, notice: 'data-rollback.capture-failed' },
  NO_CHANGES: { blockRetry: true },
  PREPARING: { blockRetry: false },
  UNKNOWN: { blockRetry: true, notice: 'data-rollback.no-retry' },
  DISCARDED: { blockRetry: false },
  EXPIRED: { blockRetry: true },
  DELETED: { blockRetry: true }
};

export function shouldRefreshRollback(backup) {
  return backup?.status === 'COMMITTED_PENDING' || (backup?.status === 'CAPTURE_FAILED' && backup.captureRetryScheduled === true);
}

export function canDownloadRollback(backup) {
  return backup?.status === 'COMMITTED' && backup.canDownload && backup.id != null;
}

export function canCreateRollbackTicket(backup, auth) {
  return canDownloadRollback(backup) && backup.canCreateRollbackTicket && !backup.rollbackTicketId && auth.includes('RDP_WORKER_ORDER_REQUEST');
}
