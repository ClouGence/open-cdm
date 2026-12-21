import { ticketApi } from '@/services/http/api/ticket';

export const EXPORT_FILE_STATUS_I18N_KEYS = {
  READY: 'ticket-export-file-status-READY',
  EXPIRED: 'ticket-export-file-status-EXPIRED',
  DELETED: 'ticket-export-file-status-DELETED'
};

const PHASE_I18N_KEYS = {
  EXECUTING: 'ticket-execution-phase-EXECUTING',
  QUERYING: 'ticket-execution-phase-QUERYING',
  CONVERTING: 'ticket-execution-phase-CONVERTING',
  PUBLISHING: 'ticket-execution-phase-PUBLISHING'
};

const REFRESH_ON_DOWNLOAD_ERROR_CODES = new Set([
  'TICKET_EXPORT_FILE_EXPIRED',
  'TICKET_EXPORT_FILE_DELETED',
  'TICKET_EXPORT_FILE_NOT_FOUND',
  'TICKET_EXPORT_DOWNLOAD_NO_PERMISSION',
  'TICKET_EXPORT_DOWNLOAD_UNAVAILABLE'
]);

const DOWNLOAD_IFRAME_CLEANUP_MS = 60000;

export function formatExportFileSize(size) {
  if (size == null || Number.isNaN(Number(size))) {
    return '-';
  }
  const value = Number(size);
  if (value < 1024) {
    return `${value} B`;
  }
  if (value < 1024 * 1024) {
    return `${(value / 1024).toFixed(1)} KB`;
  }
  if (value < 1024 * 1024 * 1024) {
    return `${(value / 1024 / 1024).toFixed(1)} MB`;
  }
  return `${(value / 1024 / 1024 / 1024).toFixed(2)} GB`;
}

export function buildAutoExecExportDownloadUrl(ticketId, fileId) {
  const baseUrl = (process.env.VUE_APP_BASE_URL || '').replace(/\/$/, '');
  const params = new URLSearchParams({
    fileId: String(fileId)
  });
  if (ticketId != null && ticketId !== '') {
    params.set('ticketId', String(ticketId));
  }
  return `${baseUrl}${ticketApi.dmTicketDownloadAutoExecExportFile}?${params.toString()}`;
}

export function parseExportDownloadError(rawText) {
  if (!rawText) {
    return null;
  }
  const text = String(rawText).trim();
  if (!text) {
    return null;
  }
  try {
    const payload = JSON.parse(text);
    if (payload && typeof payload === 'object') {
      if (payload.errorCode === 401) {
        return {
          unauthorized: true,
          code: '401',
          message: payload.message || '',
          shouldRefresh: false
        };
      }
      if (payload.success === false) {
        let code = '';
        if (payload.code != null) {
          code = String(payload.code);
        } else if (payload.errorCode != null) {
          code = String(payload.errorCode);
        }
        return {
          unauthorized: false,
          code,
          message: payload.msg || payload.message || '',
          shouldRefresh: REFRESH_ON_DOWNLOAD_ERROR_CODES.has(code)
        };
      }
    }
  } catch (e) {
    // Non-JSON responses (for example, reverse-proxy 502/503 HTML error pages) fall through to generic feedback.
  }
  return {
    unauthorized: false,
    code: '',
    message: '',
    shouldRefresh: false
  };
}

// Uses a same-origin hidden iframe so HTTP 200 attachments stream via native browser download without Blob buffering,
// while pre-commit 4xx/5xx JSON errors still surface localized feedback to the page.
export function triggerNativeExportDownload(url, { onError, onCleanup, timeoutMs = DOWNLOAD_IFRAME_CLEANUP_MS } = {}) {
  const iframe = document.createElement('iframe');
  iframe.style.display = 'none';
  iframe.setAttribute('aria-hidden', 'true');
  iframe.setAttribute('tabindex', '-1');

  let cleaned = false;
  let timerId = null;
  const cleanup = () => {
    if (cleaned) {
      return;
    }
    cleaned = true;
    if (timerId != null) {
      window.clearTimeout(timerId);
      timerId = null;
    }
    if (iframe.parentNode) {
      iframe.parentNode.removeChild(iframe);
    }
    if (onCleanup) {
      onCleanup(cleanup);
    }
  };

  document.body.appendChild(iframe);
  iframe.addEventListener('load', () => {
    if (cleaned) {
      return;
    }
    let errorInfo = null;
    try {
      const doc = iframe.contentDocument;
      let bodyText = '';
      if (doc && doc.body && doc.body.textContent) {
        bodyText = doc.body.textContent.trim();
      }
      if (!bodyText && doc && doc.URL === 'about:blank') {
        return;
      }
      errorInfo = parseExportDownloadError(bodyText);
    } catch (e) {
      errorInfo = {
        unauthorized: false,
        code: '',
        message: '',
        shouldRefresh: false
      };
    }
    cleanup();
    if (errorInfo && onError) {
      onError(errorInfo);
    }
  });

  timerId = window.setTimeout(cleanup, timeoutMs);
  iframe.src = url;
  return cleanup;
}

function formatNumber(value) {
  return Number(value).toLocaleString();
}

function formatQuantity(value, unit, t) {
  if (unit === 'BYTES') {
    return formatExportFileSize(value);
  }
  let unitKey = 'ticket-execution-unit-ROWS';
  if (unit === 'STATEMENTS') {
    unitKey = 'ticket-execution-unit-STATEMENTS';
  }
  return t(unitKey, { value: formatNumber(value) });
}

function formatRatio(processed, total, unit, t, estimated) {
  if (unit === 'BYTES') {
    const processedText = formatExportFileSize(processed);
    const totalText = formatExportFileSize(total);
    if (estimated) {
      return t('ticket-execution-progress-estimated', { processed: processedText, total: totalText });
    }
    return t('ticket-execution-progress-ratio', { processed: processedText, total: totalText });
  }
  let pair;
  if (estimated) {
    pair = t('ticket-execution-progress-estimated', { processed: formatNumber(processed), total: formatNumber(total) });
  } else {
    pair = t('ticket-execution-progress-ratio', { processed: formatNumber(processed), total: formatNumber(total) });
  }
  let unitKey = 'ticket-execution-unit-ROWS';
  if (unit === 'STATEMENTS') {
    unitKey = 'ticket-execution-unit-STATEMENTS';
  }
  return t(unitKey, { value: pair });
}

// Formats DmAutoExecStatementProgressVO according to exact/estimated/unknown total rules.
export function formatStatementProgress(statement, t) {
  if (!statement) {
    return null;
  }

  const phase = statement.phase || null;
  const phaseKey = PHASE_I18N_KEYS[phase] || 'ticket-execution-running';
  const phaseLabel = t(phaseKey);

  if (!phase) {
    return {
      phaseLabel,
      detailText: '',
      percent: null
    };
  }

  const unit = statement.unit || 'ROWS';
  const hasProcessed = statement.processedCount != null && Number(statement.processedCount) >= 0;
  let processed = null;
  if (hasProcessed) {
    processed = Number(statement.processedCount);
  }
  let total = null;
  if (statement.totalCount != null && Number(statement.totalCount) >= 0) {
    total = Number(statement.totalCount);
  }
  let estimated = Boolean(statement.estimated);
  // Zero estimate is treated as unknown total so the UI never displays 0% or 100%.
  if (estimated && total === 0) {
    total = null;
    estimated = false;
  }

  if (phase === 'EXECUTING' && total == null) {
    if (!hasProcessed || processed === 0) {
      return { phaseLabel, detailText: '', percent: null };
    }
    return {
      phaseLabel,
      detailText: t('ticket-execution-progress-affected', { processed: formatQuantity(processed, unit, t) }),
      percent: null
    };
  }

  if (total != null && hasProcessed) {
    if (estimated) {
      // Never clamp counts or show >100% when actual work exceeds an estimate.
      if (processed > total) {
        return {
          phaseLabel,
          detailText: t('ticket-execution-progress-processed', { processed: formatQuantity(processed, unit, t) }),
          percent: null
        };
      }
      return {
        phaseLabel,
        detailText: formatRatio(processed, total, unit, t, true),
        percent: null
      };
    }

    const ratioText = formatRatio(processed, total, unit, t, false);
    if (total === 0) {
      if (phase === 'CONVERTING') {
        return {
          phaseLabel,
          detailText: t('ticket-execution-progress-converted', { processed: ratioText }),
          percent: null
        };
      }
      return { phaseLabel, detailText: ratioText, percent: null };
    }

    // Percentage is shown only for an exact positive total during active progress, never as a publishing completion signal.
    if (phase === 'PUBLISHING') {
      return { phaseLabel, detailText: ratioText, percent: null };
    }

    const percent = Math.max(0, Math.min(100, Math.floor((processed * 100) / total)));
    if (phase === 'CONVERTING') {
      return {
        phaseLabel,
        detailText: t('ticket-execution-progress-converted-percent', { ratio: ratioText, percent }),
        percent
      };
    }
    return {
      phaseLabel,
      detailText: t('ticket-execution-progress-percent', { ratio: ratioText, percent }),
      percent
    };
  }

  if (hasProcessed) {
    const processedText = formatQuantity(processed, unit, t);
    if (phase === 'QUERYING') {
      return {
        phaseLabel,
        detailText: t('ticket-execution-progress-queried', { processed: processedText }),
        percent: null
      };
    }
    if (phase === 'CONVERTING') {
      return {
        phaseLabel,
        detailText: t('ticket-execution-progress-converted', { processed: processedText }),
        percent: null
      };
    }
    return {
      phaseLabel,
      detailText: t('ticket-execution-progress-processed', { processed: processedText }),
      percent: null
    };
  }

  return { phaseLabel, detailText: '', percent: null };
}
