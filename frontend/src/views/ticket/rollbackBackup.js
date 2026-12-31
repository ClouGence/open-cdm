export const rollbackStatuses = {
  COMMIT_PENDING: { blockRetry: true },
  COMMITTED_PENDING: { blockRetry: true },
  COMMITTED: { blockRetry: true },
  CAPTURE_FAILED: { blockRetry: true },
  NO_CHANGES: { blockRetry: true },
  PREPARING: { blockRetry: false },
  UNKNOWN: { blockRetry: true },
  DISCARDED: { blockRetry: false },
  EXPIRED: { blockRetry: true },
  DELETED: { blockRetry: true }
};

export function hasLinkedRollbackBackup(backup) {
  if (!backup) return false;
  if (backup.id != null) return true;
  return Boolean(backup.status && !['NO_CHANGES', 'DISCARDED'].includes(backup.status));
}

export function shouldRefreshRollback(backup) {
  return backup?.status === 'COMMITTED_PENDING' || (backup?.status === 'CAPTURE_FAILED' && backup.captureRetryScheduled === true);
}

export function canDownloadRollback(backup) {
  return backup?.status === 'COMMITTED' && backup.canDownload && backup.id != null;
}

export function canCreateRollbackTicket(backup, auth) {
  return canDownloadRollback(backup) && backup.canCreateRollbackTicket && !backup.rollbackTicketId && auth.includes('RDP_WORKER_ORDER_REQUEST');
}

export function canRetryRollbackCapture(backup, auth) {
  return backup?.status === 'CAPTURE_FAILED' && Boolean(backup.canRetry) && backup.id != null && auth.includes('RDP_WORKER_ORDER_REQUEST');
}
