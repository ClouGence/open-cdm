<template>
  <div class="page-shell ticket-detail-page">
    <div class="page-shell__body ticket-detail-container">
      <section class="page-section ticket-info-section">
        <div class="ticket-info-section__header">
          <div class="ticket-info-section__heading">
            <div class="ticket-info-section__label">{{ $t('ticket-information') }}</div>
            <div class="ticket-info-section__title" :title="ticketDetail.ticketTitle || '-'">
              {{ ticketDetail.ticketTitle || '-' }}
            </div>
          </div>
          <div class="ticket-overview__actions">
            <Button @click="handleCopyTicketUrl">{{ $t('fu-zhi-lian-jie') }}</Button>
            <Button
              v-if="
                ['DM_QUERY', 'DM_CHANGE'].includes(ticketDetail.approBiz) &&
                ticketDetail.contentType === 'INLINE' &&
                myAuth.includes('RDP_WORKER_ORDER_REQUEST')
              "
              @click="$router.push({ path: '/ticket_create', query: { sourceTicketId: ticketId } })"
            >
              {{ $t('ticket-create-similar') }}
            </Button>
            <Button type="primary" v-if="ticketDetail.pcUrl" @click="handleGoToTheApproval">
              {{ thirdPartyName[ticketDetail.approType] }}
            </Button>
            <Button v-if="ticketDetail.canClose" @click="handleShowCloseTicketModal">
              {{ $t('guan-bi') }}
            </Button>
            <Button :disabled="loading" :aria-busy="loading" :aria-label="$t('shua-xin')" @click="getTicketDetail('refresh')">
              <span class="ticket-refresh-icon" aria-hidden="true">
                <Icon v-if="loading" type="ios-loading" class="ivu-load-loop" />
                <CustomIcon v-else type="icon-v2-Refresh" />
              </span>
            </Button>
          </div>
        </div>
        <div class="ticket-overview">
          <div v-if="ticketDetail.approBiz === 'DM_QUERY'" class="ticket-overview__purpose">
            <span class="ticket-meta-item__label">{{ $t('ticket-purpose') }}</span>
            <template v-if="ticketDetail.purpose === 'EXPORT'">
              <strong>{{ $t('shu-ju-dao-chu') }}</strong>
              <span class="ticket-meta-item__label">{{ $t('dao-chu-ge-shi') }}</span>
              <strong>{{ $t('ticket-export-format.' + ticketDetail.exportFormat) }}</strong>
            </template>
            <span v-else-if="ticketDetail.purpose === 'IMPORT'">{{ $t('imp-title') + ' · ' + ticketDetail.importFormat }}</span>
            <span v-else>{{ $t('ticket-purpose-execute') }}</span>
          </div>
          <div
            :class="[
              'ticket-overview__primary-grid',
              { 'ticket-overview__primary-grid--with-target-database': ['DM_QUERY', 'DM_CHANGE'].includes(ticketDetail.approBiz) }
            ]"
          >
            <div class="ticket-meta-item">
              <span class="ticket-meta-item__label">{{ $t('ticket-number') }}</span>
              <span class="ticket-meta-item__value ticket-meta-item__ticket-id">
                <strong>{{ ticketDetail.bizId || `#${ticketDetail.id || ticketId}` }}</strong>
                <button
                  type="button"
                  class="ticket-meta-item__copy"
                  :aria-label="$t('fu-zhi')"
                  :title="$t('fu-zhi')"
                  @click="copyText(ticketDetail.bizId || `#${ticketDetail.id || ticketId}`)"
                >
                  <Icon type="ios-copy-outline" />
                </button>
              </span>
            </div>
            <div class="ticket-meta-item">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-person-outline" />
                {{ $t('shen-qing-ren') }}
              </span>
              <span class="ticket-meta-item__value">
                {{ ticketDetail.userName || '-' }}
              </span>
            </div>
            <div v-if="['DM_QUERY', 'DM_CHANGE'].includes(ticketDetail.approBiz)" class="ticket-meta-item ticket-meta-item--target-database">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-server-outline" />
                {{ $t('db-shi-li-ku-ming') }}
              </span>
              <Poptip
                transfer
                trigger="hover"
                placement="top-start"
                popper-class="description-popup"
                :content="ticketDetail.targetInfo"
                :disabled="!ticketDetail.targetInfo"
              >
                <span class="ticket-meta-item__value ticket-meta-item__database">
                  <DataSourceIcon
                    class="ticket-meta-item__database-icon"
                    :type="ticketDetail.dataSourceType || 'DataBase'"
                    :instanceType="ticketDetail.dsDeployType"
                    size="24px"
                    leftMargin="0"
                  />
                  <span class="ticket-meta-item__database-info">
                    <span class="ticket-meta-item__database-name">
                      {{ ticketDetail.dataSourceDesc || ticketDetail.dataSourceInstName || '-' }}
                    </span>
                    <span class="ticket-meta-item__database-path">
                      {{ formatResourcePath(ticketDetail.targetInfo) }}
                    </span>
                  </span>
                </span>
              </Poptip>
            </div>
            <div class="ticket-meta-item">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-layers-outline" />
                {{ $t('ticket-application-template') }}
              </span>
              <span class="ticket-meta-item__value">
                <img v-if="ticketDetail.approType === 'Internal'" class="ticket-meta-item__product-icon" :src="cloudDmMark" alt="CloudDM" />
                <CustomIcon
                  v-else-if="ticketDetail.approType"
                  :type="`icon-v2-${ticketDetail.approType}`"
                  :instanceType="ticketDetail.dsDeployType"
                />
                {{ ticketDetail.approTemplateName || ticketDetail.approTypeName || '-' }}
              </span>
            </div>
          </div>

          <div
            :class="[
              'ticket-overview__secondary-grid',
              {
                'ticket-overview__secondary-grid--with-target-database': ['DM_QUERY', 'DM_CHANGE'].includes(ticketDetail.approBiz),
                'ticket-overview__secondary-grid--with-backup': hasLinkedBackup
              }
            ]"
          >
            <div class="ticket-meta-item">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-time-outline" />
                {{ $t('chuang-jian-shi-jian') }}
              </span>
              <span>{{ ticketDetail.gmtCreate || '-' }}</span>
            </div>
            <div class="ticket-meta-item">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-time-outline" />
                {{ $t('wan-cheng-shi-jian') }}
              </span>
              <span>{{ ticketDetail.finishTime || '-' }}</span>
            </div>
            <div class="ticket-meta-item ticket-meta-item--description">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-document-outline" />
                {{ $t('miao-shu') }}
              </span>
              <Poptip
                transfer
                trigger="hover"
                placement="top-start"
                popper-class="description-popup"
                :content="ticketDetail.description"
                :disabled="!ticketDetail.description"
              >
                <span class="ticket-meta-item__description">{{ ticketDetail.description || '-' }}</span>
              </Poptip>
            </div>
            <div v-if="hasLinkedBackup" class="ticket-meta-item ticket-meta-item--backup">
              <span class="ticket-meta-item__label ticket-meta-item__label--with-icon">
                <Icon type="ios-filing-outline" />
                {{ $t('data-rollback.linked-backup') }}
              </span>
              <span>
                <router-link class="ticket-meta-item__link" :to="linkedBackupRoute">{{ linkedBackupText }}</router-link>
              </span>
            </div>
          </div>
          <div
            v-if="ticketDetail.ticketStatus === 'FAILED' && ticketDetail.statusMessage && !hasBlockingAnalysisFailure"
            class="ticket-overview__error"
          >
            <Icon type="ios-alert-outline" />
            <span>{{ ticketDetail.statusMessage }}</span>
          </div>
        </div>
      </section>

      <section v-if="ticketProgressSteps.length" class="page-section ticket-progress-card">
        <div class="page-section__title">{{ $t('jin-du') }}</div>
        <div class="ticket-progress-section">
          <div class="ticket-progress-scroll">
            <div class="ticket-progress">
              <template v-for="(step, index) in ticketProgressSteps" :key="step.key">
                <button
                  type="button"
                  :class="['ticket-progress-step', `ticket-progress-step--${step.state}`, { 'is-selected': selectedStepKey === step.key }]"
                  :aria-current="step.state === 'active' ? 'step' : null"
                  :aria-pressed="selectedStepKey === step.key"
                  @click="selectTicketStep(step)"
                >
                  <span class="ticket-progress-step__icon"><Icon :type="step.icon" /></span>
                  <span class="ticket-progress-step__content">
                    <strong>{{ step.title }}</strong>
                    <span>{{ step.time || '-' }}</span>
                    <span v-if="step.stage === 'APPROVAL' || step.state === 'canceled'" class="ticket-progress-step__handler">
                      {{ step.statusText }}
                    </span>
                    <span v-else class="ticket-progress-step__handler" :title="step.handler || '-'">
                      {{ $t('chu-li-ren') }}：{{ step.handler || '-' }}
                    </span>
                  </span>
                </button>
                <span
                  v-if="index < ticketProgressSteps.length - 1"
                  :class="[
                    'ticket-progress-connector',
                    { 'is-reached': ['active', 'finished', 'failed'].includes(ticketProgressSteps[index + 1].state) }
                  ]"
                ></span>
              </template>
            </div>
          </div>
        </div>

        <div v-if="selectedTicketStep" class="ticket-step-detail">
          <div class="page-section__title">{{ $t('ticket-step-details') }}</div>
          <div class="ticket-step-summary">
            <div class="ticket-step-summary__item">
              <span>{{ $t('ticket-current-step') }}</span>
              <strong class="ticket-step-name">{{ selectedTicketStep.title }}</strong>
            </div>
            <div class="ticket-step-summary__item">
              <span>
                {{ selectedTicketStep.stage === 'APPROVAL' && approvalProgressSteps.length ? $t('ticket-approval-progress') : $t('chu-li-ren') }}
              </span>
              <strong v-if="selectedTicketStep.stage === 'APPROVAL' && approvalProgressSteps.length">
                {{ $t('ticket-approval-completed-stages', { completed: approvalCompletedCount, total: approvalProgressSteps.length }) }}
              </strong>
              <div v-else-if="selectedTicketStep.handlers.length" v-processor-overflow class="ticket-processors">
                <img
                  v-if="selectedTicketStep.handlers.length === 1 && selectedTicketStep.handlers[0] === 'CloudDM'"
                  class="ticket-meta-item__product-icon"
                  :src="cloudDmMark"
                  alt="CloudDM"
                />
                <span class="ticket-processors__summary" :title="selectedTicketStep.handlers.join(', ')">
                  {{ selectedTicketStep.handlers.join(', ') }}
                </span>
                <button
                  type="button"
                  class="ticket-processors__more"
                  @click="
                    processorActivityIndex = null;
                    showProcessorsModal = true;
                  "
                >
                  {{ $t('cha-kan-geng-duo') }}
                </button>
              </div>
              <strong v-else>-</strong>
            </div>
            <div class="ticket-step-summary__item">
              <span>{{ $t('kai-shi-shi-jian') }}</span>
              <strong>{{ selectedTicketStep.startTime || '-' }}</strong>
            </div>
            <div class="ticket-step-summary__item">
              <span>{{ $t('zhuang-tai') }}</span>
              <strong :class="['analysis-item-status', `status-${selectedTicketStep.statusClass}`]">{{ selectedTicketStep.statusText }}</strong>
            </div>
          </div>

          <div v-if="selectedTicketRejectionReason" class="ticket-step-rejection-reason">
            <span class="ticket-step-rejection-reason__icon">
              <Icon type="ios-alert-outline" />
            </span>
            <strong>{{ $t('ticket-rejection-reason') }}</strong>
            <p>{{ selectedTicketRejectionReason }}</p>
          </div>

          <div v-if="approvalProgressSteps.length" class="ticket-approval-overview">
            <ol class="analysis-summary-list ticket-approval-progress" :aria-label="$t('ticket-approval-progress')">
              <li v-for="step in approvalProgressSteps" :key="step.key" :class="['ticket-approval-stage', `ticket-approval-stage--${step.state}`]">
                <div class="analysis-summary-item ticket-approval-stage__details">
                  <div
                    class="analysis-summary-row ticket-approval-row"
                    role="button"
                    tabindex="0"
                    :aria-current="step.state === 'active' ? 'step' : null"
                    :aria-expanded="expandedApprovalStepKeys.includes(step.key)"
                    :aria-controls="`approval-result-${step.key}`"
                    @click="toggleApprovalStep(step.key)"
                    @keydown.enter.prevent="toggleApprovalStep(step.key)"
                    @keydown.space.prevent="toggleApprovalStep(step.key)"
                  >
                    <span
                      :class="['analysis-summary-row__expand', { 'is-expanded': expandedApprovalStepKeys.includes(step.key) }]"
                      aria-hidden="true"
                    >
                      <Icon type="ios-arrow-forward" />
                    </span>
                    <span class="analysis-summary-row__icon" aria-hidden="true">
                      <Icon :type="step.approvalActivity?.approverType === participantTypes.PERSON ? 'ios-person-outline' : 'ios-people-outline'" />
                    </span>
                    <strong>{{ step.title }}</strong>
                    <span :class="['analysis-item-status', `status-${step.statusClass}`]">{{ step.statusText }}</span>
                    <span class="ticket-approval-row__rule">
                      <template v-if="step.approvalActivity">
                        {{
                          $t('approval-task-count', {
                            approved: step.approvalActivity.approvedCount,
                            required: step.approvalActivity.requiredCount
                          })
                        }}
                      </template>
                      <template v-else>{{ $t('ticket-approval-any-person') }}</template>
                    </span>
                  </div>
                  <div
                    :id="`approval-result-${step.key}`"
                    :class="['analysis-result-collapse', { 'is-expanded': expandedApprovalStepKeys.includes(step.key) }]"
                    :aria-hidden="!expandedApprovalStepKeys.includes(step.key)"
                    :inert="!expandedApprovalStepKeys.includes(step.key)"
                  >
                    <div class="analysis-result-collapse__content">
                      <div class="analysis-result-details analysis-result-details--table ticket-approval-table">
                        <Table :columns="approvalTaskColumns" :data="step.approvalTasks" :scroll="{ x: 786 }" border size="small">
                          <template #result="{ row }">
                            <span
                              v-if="row.status"
                              :class="[
                                'analysis-item-status',
                                {
                                  'status-finished': row.status === approvalTaskStatuses.APPROVED,
                                  'status-failed': row.status === approvalTaskStatuses.REJECTED,
                                  'status-active': row.status === approvalTaskStatuses.PENDING,
                                  'status-init': [approvalTaskStatuses.WAITING, approvalTaskStatuses.CANCELED].includes(row.status)
                                }
                              ]"
                            >
                              {{ $t(`approval-task-${row.status}`) }}
                            </span>
                            <span v-else>-</span>
                          </template>
                          <template #approvalTime="{ row }">
                            <span v-if="[approvalTaskStatuses.APPROVED, approvalTaskStatuses.REJECTED].includes(row.status) && row.finishTime">
                              {{ formatTime(row.finishTime, 'YYYY-MM-DD HH:mm:ss') }}
                            </span>
                            <span v-else>-</span>
                          </template>
                          <template #comment="{ row }">
                            <span class="ticket-approval-comment">{{ row.comment || '-' }}</span>
                          </template>
                          <template #approvalAction="{ row }">
                            <Button
                              v-if="canApproveTask(step, row)"
                              class="ticket-approval-action"
                              type="primary"
                              size="small"
                              @click="handleShowApprovalModal(step.approvalActivity?.processActivityId)"
                            >
                              {{ $t('shen-pi') }}
                            </Button>
                            <span v-else>-</span>
                          </template>
                        </Table>
                      </div>
                    </div>
                  </div>
                </div>
              </li>
            </ol>
          </div>

          <div
            v-if="['CONFIRM', 'EXECUTION'].includes(selectedTicketStep.stage) && canConfirmExecution"
            class="analysis-summary-list ticket-execute-config"
          >
            <div class="analysis-summary-item">
              <div
                class="analysis-summary-row"
                role="button"
                tabindex="0"
                :aria-expanded="executionConfigExpanded"
                aria-controls="ticket-execute-config-content"
                @click="executionConfigExpanded = !executionConfigExpanded"
                @keydown.enter.prevent="executionConfigExpanded = !executionConfigExpanded"
                @keydown.space.prevent="executionConfigExpanded = !executionConfigExpanded"
              >
                <span :class="['analysis-summary-row__expand', { 'is-expanded': executionConfigExpanded }]" aria-hidden="true">
                  <Icon type="ios-arrow-forward" />
                </span>
                <span class="analysis-summary-row__icon" aria-hidden="true"><Icon type="ios-play-outline" /></span>
                <strong>{{ $t('gong-dan-zhi-xing') }}</strong>
                <span :class="['analysis-item-status', `status-${selectedTicketStep.statusClass}`]">{{ selectedTicketStep.statusText }}</span>
                <span class="analysis-summary-row__result">{{ executionModeText }}</span>
              </div>
              <div
                id="ticket-execute-config-content"
                :class="['analysis-result-collapse', { 'is-expanded': executionConfigExpanded }]"
                :aria-hidden="!executionConfigExpanded"
                :inert="!executionConfigExpanded"
              >
                <div class="analysis-result-collapse__content">
                  <div class="analysis-result-details">
                    <Form class="ticket-execute-form" :model="confirmInfo.autoExecConfig" label-position="top">
                      <FormItem :label="$t('ticket-execution-method')" prop="autoExecType">
                        <RadioGroup class="ticket-execute-mode-options" v-model="confirmInfo.autoExecConfig.autoExecType">
                          <Radio v-if="ticketDetail.purpose !== 'EXPORT'" label="MANUAL_EXEC">
                            {{ $t('yi-shou-dong-wan-cheng') }}
                          </Radio>
                          <Radio label="IMMEDIATE">{{ $t('li-ji-zhi-xing') }}</Radio>
                          <Radio label="SPECIFY_TIME">{{ $t('ding-shi-zhi-xing') }}</Radio>
                        </RadioGroup>
                      </FormItem>
                      <FormItem v-if="confirmInfo.autoExecConfig.autoExecType === 'SPECIFY_TIME'" :label="$t('zhi-hang-shi-jian')">
                        <a-date-picker
                          class="ticket-execute-schedule"
                          v-model:value="confirmInfo.autoExecConfig.execTime"
                          show-time
                          format="YYYY-MM-DD HH:mm:ss"
                          :placeholder="$t('qing-xuan-ze-zhi-hang-shi-jian')"
                        />
                      </FormItem>
                      <FormItem prop="enableRollbackBackup" v-if="showRollbackBackup && !useOnlineDdl">
                        <template #label>
                          <span class="ticket-transaction-label">
                            {{ $t('data-rollback.switch-label') }}
                            <Poptip trigger="hover" transfer popper-class="description-popup" :content="$t('data-rollback.switch-tip')">
                              <Icon type="ios-help-circle-outline" :size="16" role="img" :aria-label="$t('shuo-ming')" />
                            </Poptip>
                          </span>
                        </template>
                        <RadioGroup
                          class="ticket-execute-mode-options"
                          :model-value="Number(confirmInfo.autoExecConfig.enableRollbackBackup)"
                          @on-change="handleRollbackBackupToggle($event === 1)"
                        >
                          <Radio :label="1">{{ $t('kai-qi-0') }}</Radio>
                          <Radio :label="0">{{ $t('guan-bi') }}</Radio>
                        </RadioGroup>
                      </FormItem>
                      <FormItem
                        v-if="onlineDdlAvailable && confirmInfo.autoExecConfig.autoExecType !== 'MANUAL_EXEC'"
                        :label="$t('ticket-execution-ddl-type')"
                        prop="ddlExecType"
                      >
                        <RadioGroup class="ticket-execute-mode-options" v-model="confirmInfo.autoExecConfig.ddlExecType">
                          <Radio label="DIRECT">{{ $t('ticket-execution-ddl-type-direct') }}</Radio>
                          <Radio label="ONLINE_DDL">{{ $t('ticket-execution-ddl-type-online') }}</Radio>
                        </RadioGroup>
                      </FormItem>
                      <div v-if="useOnlineDdl" class="ticket-ddl-tip">{{ $t('ticket-execution-ddl-known-limit') }}</div>
                      <FormItem
                        prop="enableTransactional"
                        v-if="
                          ticketDetail.purpose !== 'EXPORT' &&
                          confirmInfo.autoExecConfig.autoExecType !== 'MANUAL_EXEC' &&
                          !useOnlineDdl &&
                          !isCk(ticketDetail.dataSourceType) &&
                          !isMongoDB(ticketDetail.dataSourceType)
                        "
                      >
                        <template #label>
                          <span class="ticket-transaction-label">
                            {{ $t('shi-wu') }}
                            <Poptip
                              trigger="hover"
                              transfer
                              popper-class="description-popup"
                              :content="$t('ru-guo-sql-yu-ju-zhong-cun-zai-fei-dml-yu-ju-ke-neng-hui-bei-fen-wei-duo-ge-shi-wu-zhi-hang')"
                            >
                              <Icon type="ios-help-circle-outline" :size="16" role="img" :aria-label="$t('shuo-ming')" />
                            </Poptip>
                          </span>
                        </template>
                        <RadioGroup
                          class="ticket-execute-mode-options"
                          :model-value="Number(confirmInfo.autoExecConfig.enableTransactional)"
                          @on-change="confirmInfo.autoExecConfig.enableTransactional = $event === 1"
                        >
                          <Radio :label="1" :disabled="confirmInfo.autoExecConfig.enableRollbackBackup">{{ $t('kai-qi-0') }}</Radio>
                          <Radio :label="0" :disabled="confirmInfo.autoExecConfig.enableRollbackBackup">{{ $t('guan-bi') }}</Radio>
                        </RadioGroup>
                      </FormItem>
                      <FormItem :label="$t('bei-zhu')">
                        <a-textarea class="ticket-execute-comment" v-model:value="confirmInfo.comment" :rows="3" />
                      </FormItem>
                    </Form>
                    <div class="ticket-execute-config__actions">
                      <Button type="primary" :loading="confirmSubmitting" :disabled="confirmSubmitting" @click="handleConfirmTicket">
                        {{ $t('ticket-execution-confirm') }}
                      </Button>
                      <Button
                        :disabled="confirmSubmitting"
                        @click="
                          resetExecutionConfig();
                          executionConfigExpanded = false;
                        "
                      >
                        {{ $t('qu-xiao') }}
                      </Button>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <template v-if="selectedTicketStep.stage === 'EXPLAIN' && analysisItems.length">
            <div class="analysis-summary-list">
              <div
                v-for="item in analysisItems"
                :key="item.activityTitle"
                :class="[
                  'analysis-summary-item',
                  {
                    'analysis-summary-item--table': ['BEHAVIOR_ANALYSIS', 'DML_EXPLAIN'].includes(item.activityTitle),
                    'is-expanded': ['BEHAVIOR_ANALYSIS', 'DML_EXPLAIN'].includes(item.activityTitle) && isAnalysisResultExpanded(item.activityTitle)
                  }
                ]"
              >
                <div
                  class="analysis-summary-row"
                  role="button"
                  tabindex="0"
                  :aria-label="isAnalysisResultExpanded(item.activityTitle) ? $t('ticket-collapse-details') : $t('ticket-expand-details')"
                  :aria-expanded="isAnalysisResultExpanded(item.activityTitle)"
                  :aria-controls="`analysis-result-${item.activityTitle}`"
                  @click="toggleAnalysisResult(item.activityTitle)"
                  @keydown.enter.prevent="toggleAnalysisResult(item.activityTitle)"
                  @keydown.space.prevent="toggleAnalysisResult(item.activityTitle)"
                >
                  <span :class="['analysis-summary-row__expand', { 'is-expanded': isAnalysisResultExpanded(item.activityTitle) }]" aria-hidden="true">
                    <Icon type="ios-arrow-forward" />
                  </span>
                  <span class="analysis-summary-row__icon">
                    <Icon :type="analysisTypeIcon(item.activityTitle)" />
                  </span>
                  <strong>{{ analysisTypeText(item.activityTitle) }}</strong>
                  <span :class="['analysis-item-status', analysisStatusClass(item.activityStatus)]">
                    {{ analysisStatusText(item.activityStatus) }}
                  </span>
                  <span class="analysis-summary-row__result">
                    {{ analysisSummaryText(item) }}
                  </span>
                  <span class="analysis-summary-row__elapsed">
                    <span>{{ $t('hao-shi') }}</span>
                    {{ analysisElapsed(item) }}
                  </span>
                </div>

                <div
                  :id="`analysis-result-${item.activityTitle}`"
                  :class="['analysis-result-collapse', { 'is-expanded': isAnalysisResultExpanded(item.activityTitle) }]"
                  :aria-hidden="!isAnalysisResultExpanded(item.activityTitle)"
                  :inert="!isAnalysisResultExpanded(item.activityTitle)"
                >
                  <div class="analysis-result-collapse__content">
                    <div
                      :class="[
                        'analysis-result-details',
                        { 'analysis-result-details--table': ['BEHAVIOR_ANALYSIS', 'DML_EXPLAIN', 'AI_ANALYSIS'].includes(item.activityTitle) }
                      ]"
                    >
                      <div class="page-panel-body">
                        <template v-if="item.activityTitle === 'BEHAVIOR_ANALYSIS'">
                          <Table
                            v-if="recognizedBehaviorRows.length"
                            :columns="recognizedContentColumns"
                            :data="recognizedBehaviorRows"
                            border
                            size="small"
                          >
                            <template #resourceType="{ row }">
                              <Tag>{{ row.resourceType || '--' }}</Tag>
                            </template>
                            <template #actions="{ row }">
                              <Tag v-for="action in row.actionItems" :key="action.action" color="primary">
                                {{ behaviorActionText(action) }}
                              </Tag>
                            </template>
                          </Table>
                          <div v-else class="analysis-result-empty">{{ analysisEmptyText(item) }}</div>
                        </template>

                        <template v-else-if="item.activityTitle === 'SECURITY_RULE'">
                          <div v-if="analysisRuleResults.length" class="analysis-rule-toolbar">
                            <Checkbox v-model="showCheckedOnlyError">{{ $t('jin-xian-shi-yan-zhong') }}</Checkbox>
                          </div>
                          <div v-if="checkRoleResultList().length" class="validation-content">
                            <div v-for="(rule, index) in checkRoleResultList()" :key="index" class="rule-item">
                              <div class="rule-header">
                                <Tag :color="rule.ruleLevel === 'SUGGEST' ? 'warning' : 'error'" class="rule-level">
                                  {{ RULE_WARN_LEVEL[rule.ruleLevel] }}
                                </Tag>
                                <span class="rule-name">{{ rule.name }}</span>
                                <div v-if="rule.lines && rule.lines.length" class="rule-lines">
                                  <span class="lines-label">{{ $t('wei-zhi-0') }}:</span>
                                  <span v-for="line in rule.lines" :key="line" class="lines-content">{{ line }}</span>
                                  <span v-if="rule.hitCount > rule.lines.length" class="lines-content">
                                    {{ $t('ticket-rule-location-total', { count: rule.hitCount }) }}
                                  </span>
                                </div>
                              </div>
                              <div class="rule-desc">{{ rule.desc }}</div>
                            </div>
                          </div>
                          <div v-else class="analysis-result-empty">
                            {{ analysisRuleResults.length && showCheckedOnlyError ? $t('ticket-analysis-security-passed') : analysisEmptyText(item) }}
                          </div>
                        </template>

                        <template v-else-if="item.activityTitle === 'DML_EXPLAIN'">
                          <Table
                            v-if="item.explainResults && item.explainResults.length"
                            :columns="dmlExplainTableColumns()"
                            :data="dmlExplainRows(item)"
                            border
                            size="small"
                          >
                            <template #estimatedAffectedRows="{ row }">
                              <span>{{ row.estimatedAffectedRows ?? '--' }}</span>
                            </template>
                            <template #actions="{ row }">
                              <Tag v-for="action in row.actions" :key="action" color="primary">{{ action }}</Tag>
                            </template>
                            <template #subjects="{ row }">
                              <span>{{ row.subjects.join($t('ticket-analysis-dml-explain-index-separator')) }}</span>
                            </template>
                            <template #statementCount="{ row }">
                              <span>{{ dmlExplainStatementText(row) }}</span>
                            </template>
                            <template #description="{ row }">
                              <span>{{ dmlExplainDescription(row) }}</span>
                            </template>
                          </Table>
                          <div v-else class="analysis-result-empty">{{ analysisEmptyText(item) }}</div>
                        </template>

                        <template v-else-if="item.activityTitle === 'AI_ANALYSIS'">
                          <Table
                            v-if="item.activityStatus === 'COMPLETED' && aiGroupedFindings.length"
                            class="ai-analysis-table"
                            :columns="aiAnalysisTableColumns()"
                            :data="aiPageFindings"
                            border
                            size="small"
                          >
                            <template #severity="{ row }">
                              <span :class="['ai-severity-pill', `is-${(row.severity || 'info').toLowerCase()}`]">
                                {{ aiSeverityText(row.severity) }}
                              </span>
                            </template>
                            <template #target="{ row }">
                              <div v-for="(val, idx) in aiTargetLines(row.targets)" :key="`target-${idx}`" class="ai-table-obj-line" :title="val">
                                {{ val }}
                              </div>
                            </template>
                            <template #sql="{ row }">
                              <div
                                v-if="row.sql"
                                class="ai-table-sql-preview"
                                :title="$t('ticket-analysis-ai-sql-click-tip')"
                                @click="handleShowAiSqlModal(row.sql)"
                              >
                                {{ formatAiSqlPreview(row.sql) }}
                              </div>
                              <span v-else class="ai-table-obj">{{ row.sql || '--' }}</span>
                            </template>
                            <template #overallDiagnosis="{ row }">
                              <span class="ai-table-overall">{{ aiOverallDiagnosisText(row) }}</span>
                            </template>
                            <template #action="{ row }">
                              <Button type="text" size="small" class="ai-table-detail-btn" @click="handleShowAiDetailModal(row)">
                                {{ $t('ticket-analysis-ai-view-detail') }}
                              </Button>
                            </template>
                          </Table>
                          <div v-else class="analysis-result-empty">
                            {{ item.activityStatus === 'COMPLETED' ? $t('ticket-analysis-ai-passed') : analysisEmptyText(item) }}
                          </div>
                          <div v-if="item.activityStatus === 'COMPLETED' && aiGroupedFindings.length > aiPageSize" class="ticket-table-pagination">
                            <Page v-model="aiPage" :page-size="aiPageSize" :total="aiGroupedFindings.length" :simple="narrowViewport" size="small" />
                          </div>
                        </template>

                        <div v-else class="analysis-result-empty">{{ analysisEmptyText(item) }}</div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </template>

          <template v-else-if="selectedTicketStep.stage === 'EXECUTION' && autoExec && ['DM_QUERY', 'DM_CHANGE'].includes(ticketType)">
            <div class="analysis-summary-list">
              <div :class="['analysis-summary-item', 'ticket-execution-card', { 'is-expanded': taskExecutionExpanded }]">
                <div class="analysis-summary-row ticket-execution-summary-row" @click="taskExecutionExpanded = !taskExecutionExpanded">
                  <button
                    type="button"
                    :class="['analysis-summary-row__expand', { 'is-expanded': taskExecutionExpanded }]"
                    :aria-label="taskExecutionExpanded ? $t('ticket-collapse-details') : $t('ticket-expand-details')"
                    :aria-expanded="taskExecutionExpanded"
                    aria-controls="ticket-execution-result"
                    @click.stop="taskExecutionExpanded = !taskExecutionExpanded"
                  >
                    <Icon type="ios-arrow-forward" />
                  </button>
                  <span class="analysis-summary-row__icon ticket-execution-summary-row__icon">
                    <Icon type="ios-play-outline" />
                  </span>
                  <strong>{{ $t('ren-wu-zhi-hang') }}</strong>
                  <span class="ticket-execution-status-wrap">
                    <Poptip v-if="!autoExecJobInfo.normal" :content="autoExecJobInfo.message" trigger="hover">
                      <Icon type="ios-alert-outline" />
                    </Poptip>
                    <span :class="['ticket-execution-status', `is-${autoExecJobInfo.status || 'INIT'}`]">
                      {{ autoExecJobStatusText(autoExecJobInfo.status) }}
                    </span>
                  </span>
                  <div class="ticket-execution-context">
                    <span v-if="autoExecJobInfo.execTime">{{ $t('ji-hua-zhi-hang-shi-jian') }} {{ autoExecJobInfo.execTime }}</span>
                    <span v-if="autoExecJobInfo.workerIp">{{ $t('ji-qi-ip-0') }} {{ autoExecJobInfo.workerIp }}</span>
                    <span v-if="autoExecJobInfo.workerStatus">{{ $t('ji-qi-zhuang-tai-0') }} {{ autoExecJobInfo.workerStatus }}</span>
                    <span v-if="isOnlineDdlJob">{{ $t('ticket-execution-ddl-type-online') }}</span>
                  </div>
                  <div class="ticket-execution-actions table-row-actions" @click.stop>
                    <Button v-if="autoExecJobInfo.canEnd" type="text" size="small" @click="handleShowEndAutoExecJobModal">
                      <Icon type="ios-close-circle-outline" />
                      {{ $t('ticket-execution-action-terminate') }}
                    </Button>
                    <Button v-if="autoExecJobInfo.canRestart && !sqlRetryBlocked" type="text" size="small" @click="handleShowRetryAutoExecJobModal">
                      {{ $t('hui-fu') }}
                    </Button>
                    <Button v-if="autoExecJobInfo.canRetry && !sqlRetryBlocked" type="text" size="small" @click="handleShowRetryAutoExecJobModal">
                      {{ $t('zhong-shi') }}
                    </Button>
                    <Button type="text" size="small" @click="handleAutoExecLog(null)">
                      <Icon type="ios-list-box-outline" />
                      {{ $t('ticket-execution-scheduling-log') }}
                    </Button>
                    <Button type="text" size="small" @click="handleRefreshTaskList">
                      <Icon type="md-refresh" />
                      {{ $t('shua-xin') }}
                    </Button>
                  </div>
                </div>

                <div
                  id="ticket-execution-result"
                  :class="['analysis-result-collapse', { 'is-expanded': taskExecutionExpanded }]"
                  :aria-hidden="!taskExecutionExpanded"
                  :inert="!taskExecutionExpanded"
                >
                  <div class="analysis-result-collapse__content">
                    <div class="analysis-result-details analysis-result-details--table">
                      <div v-if="showAutoExecProgressStrip" class="ticket-execution-progress-strip">
                        <div class="ticket-execution-progress-strip__summary">
                          <span v-if="autoExecProgress && autoExecProgress.totalTaskCount > 0">
                            {{
                              $t('ticket-execution-progress-summary', {
                                finished: autoExecProgress.finishedTaskCount,
                                total: autoExecProgress.totalTaskCount
                              })
                            }}
                          </span>
                          <span v-if="autoExecProgress && autoExecProgress.skippedTaskCount > 0" class="ticket-execution-progress-strip__meta">
                            {{ $t('ticket-execution-progress-skipped', { count: autoExecProgress.skippedTaskCount }) }}
                          </span>
                          <span
                            v-if="autoExecProgress && autoExecProgress.failedTaskCount > 0"
                            class="ticket-execution-progress-strip__meta is-failed"
                          >
                            {{ $t('ticket-execution-progress-failed', { count: autoExecProgress.failedTaskCount }) }}
                          </span>
                          <span v-if="isExportTicket && autoExecExportFiles.length > 0" class="ticket-execution-progress-strip__meta">
                            {{ $t('ticket-export-file-count', { count: autoExecExportFiles.length }) }}
                          </span>
                          <span
                            v-if="isExportTicket && autoExecExportFilesLoaded && !autoExecExportCanDownload"
                            class="ticket-execution-progress-strip__notice"
                          >
                            {{ $t('ticket-export-download-applicant-only') }}
                          </span>
                        </div>
                        <div v-if="currentStatementProgress" class="ticket-execution-progress-strip__current">
                          <span
                            v-if="autoExecProgress && autoExecProgress.currentTask && autoExecProgress.currentTask.executeOrder != null"
                            class="ticket-execution-progress-strip__order"
                          >
                            {{ $t('ticket-execution-current-statement', { order: autoExecProgress.currentTask.executeOrder }) }}
                          </span>
                          <span class="ticket-execution-progress-strip__phase">{{ currentStatementProgress.phaseLabel }}</span>
                          <span v-if="currentStatementProgress.detailText" class="ticket-execution-progress-strip__detail">
                            {{ currentStatementProgress.detailText }}
                          </span>
                          <div
                            v-if="currentStatementProgress.percent != null"
                            class="ticket-execution-progress-track"
                            role="progressbar"
                            :aria-valuenow="currentStatementProgress.percent"
                            aria-valuemin="0"
                            aria-valuemax="100"
                          >
                            <div class="ticket-execution-progress-track__fill" :style="{ width: `${currentStatementProgress.percent}%` }"></div>
                          </div>
                        </div>
                      </div>
                      <div class="ticket-execution-table">
                        <Table :columns="effectiveAutoExecTaskColumns" :data="autoExecTaskList" border size="small">
                          <template #status="{ row }">
                            <div class="ticket-task-status-cell">
                              <span :class="['ticket-task-status', `is-${row.status}`]">
                                {{ autoExecTaskStatusText(row.status) }}
                              </span>
                              <span
                                v-if="!isExportTicket && !isOnlineDdlJob && taskStatementProgressText(row)"
                                class="ticket-task-status-cell__progress"
                              >
                                {{ taskStatementProgressText(row) }}
                              </span>
                            </div>
                          </template>
                          <template #exportFile="{ row }">
                            <div v-if="exportFileForTask(row)" class="ticket-export-file-cell">
                              <div class="ticket-export-file-cell__head">
                                <span class="ticket-export-file-cell__name" :title="exportFileForTask(row).fileName">
                                  {{ exportFileForTask(row).fileName }}
                                </span>
                                <span :class="['ticket-export-file-status', `is-${exportFileForTask(row).status}`]">
                                  {{ exportFileStatusText(exportFileForTask(row).status) }}
                                </span>
                              </div>
                              <div class="ticket-export-file-cell__meta">
                                <span>{{ exportFileFormatLabel(exportFileForTask(row).fileFormat) }}</span>
                                <span>
                                  {{
                                    $t('ticket-export-file-rows', {
                                      count: Number(exportFileForTask(row).rowCount || 0).toLocaleString()
                                    })
                                  }}
                                </span>
                                <span>{{ formatFileSize(exportFileForTask(row).fileSize) }}</span>
                                <span v-if="exportFileForTask(row).expireTimeMs">
                                  {{
                                    $t('ticket-export-file-expire', {
                                      time: formatTime(exportFileForTask(row).expireTimeMs, 'YYYY-MM-DD HH:mm:ss')
                                    })
                                  }}
                                </span>
                              </div>
                            </div>
                            <div v-else-if="row.status === 'EXECUTING' && taskStatementProgress(row)" class="ticket-export-file-progress">
                              <div class="ticket-export-file-progress__text">
                                <span class="ticket-export-file-progress__phase">{{ taskStatementProgress(row).phaseLabel }}</span>
                                <span v-if="taskStatementProgress(row).detailText">{{ taskStatementProgress(row).detailText }}</span>
                              </div>
                              <div
                                v-if="taskStatementProgress(row).percent != null"
                                class="ticket-execution-progress-track ticket-execution-progress-track--inline"
                                role="progressbar"
                                :aria-valuenow="taskStatementProgress(row).percent"
                                aria-valuemin="0"
                                aria-valuemax="100"
                              >
                                <div class="ticket-execution-progress-track__fill" :style="{ width: `${taskStatementProgress(row).percent}%` }"></div>
                              </div>
                            </div>
                            <span v-else-if="row.status === 'CANCELED'" class="ticket-export-file-empty">
                              {{ $t('ticket-export-file-skipped') }}
                            </span>
                            <span v-else-if="row.status === 'FAILED'" class="ticket-export-file-empty">
                              {{ $t('ticket-export-file-failed') }}
                            </span>
                            <span v-else class="ticket-export-file-empty">-</span>
                          </template>
                          <template #action="{ row }">
                            <div class="table-row-actions">
                              <Button
                                v-if="isExportTicket && exportFileForTask(row) && exportFileForTask(row).downloadable"
                                type="text"
                                size="small"
                                class="ticket-export-download-link"
                                :href="exportFileDownloadUrl(exportFileForTask(row).fileId)"
                                rel="noopener"
                                @click="handleExportFileDownload($event, exportFileForTask(row))"
                              >
                                {{ $t('ticket-export-download-data') }}
                              </Button>
                              <Button type="text" size="small" @click="handleAutoExecSQL(row)">
                                {{ $t('cha-kan') }}
                              </Button>
                              <Button type="text" size="small" @click="handleAutoExecLog(row)">
                                {{ $t('ticket-execution-action-log') }}
                              </Button>
                              <Button v-if="row.canSkip" type="text" size="small" @click="handleShowSkipAutoExecTaskModal(row)">
                                {{ $t('ticket-execution-action-skip') }}
                              </Button>
                              <Button v-if="row.canCancelSkip" type="text" size="small" @click="handleShowContinueAutoExecTaskModal(row)">
                                {{ $t('qu-xiao-tiao-guo') }}
                              </Button>
                            </div>
                          </template>
                        </Table>
                      </div>
                      <div class="ticket-table-pagination">
                        <Page v-model="page" :page-size="pageSize" :total="total" @on-change="handleTaskPageChange" size="small" />
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </template>

          <div
            v-else-if="
              selectedTicketStep.stage === 'EXECUTION' &&
              !ticketDetail.canExecute &&
              executionStageActivities.length &&
              ['DM_QUERY', 'DM_CHANGE'].includes(ticketType)
            "
            class="analysis-summary-list ticket-execution-stage-list"
          >
            <div class="analysis-summary-item" v-for="activity in executionStageActivities" :key="activity.activityTitle">
              <div class="analysis-summary-row ticket-execution-stage-row">
                <span class="analysis-summary-row__icon">
                  <Icon :type="executionStageIcon(activity.activityTitle)" />
                </span>
                <strong>{{ executionStageTitle(activity.activityTitle) }}</strong>
                <span :class="['analysis-item-status', analysisStatusClass(activity.activityStatus)]">
                  {{ executionStageStatusText(activity.activityStatus) }}
                </span>
                <span class="analysis-summary-row__result" :title="executionStageProgressText(activity)">
                  {{ executionStageProgressText(activity) }}
                </span>
                <span class="analysis-summary-row__elapsed">
                  <span>{{ $t('hao-shi') }}</span>
                  {{ analysisElapsed(activity) }}
                </span>
              </div>
            </div>
          </div>

          <div
            v-else-if="
              selectedTicketStep.activities.length &&
              !approvalProgressSteps.length &&
              !(['CONFIRM', 'EXECUTION'].includes(selectedTicketStep.stage) && canConfirmExecution)
            "
            class="ticket-activity-list"
          >
            <div
              class="ticket-activity-row"
              v-for="(activity, activityIndex) in selectedTicketStep.activities"
              :key="activity.processActivityId || activity.activityTitle"
            >
              <div>
                <span>{{ $t('approval-stages') }}</span>
                <strong>{{ activity.activityTitle }}</strong>
              </div>
              <div>
                <span>{{ $t('chu-li-ren') }}</span>
                <div v-if="activity.approvalUserList?.length" v-processor-overflow class="ticket-processors">
                  <span class="ticket-processors__summary" :title="activity.approvalUserList.join(', ')">
                    {{ activity.approvalUserList.join(', ') }}
                  </span>
                  <button
                    type="button"
                    class="ticket-processors__more"
                    @click="
                      processorActivityIndex = activityIndex;
                      showProcessorsModal = true;
                    "
                  >
                    {{ $t('cha-kan-geng-duo') }}
                  </button>
                </div>
                <strong v-else>-</strong>
              </div>
              <div>
                <span>{{ $t('wan-cheng-shi-jian') }}</span>
                <strong>{{ activity.finishTime || '-' }}</strong>
              </div>
              <span :class="['analysis-item-status', analysisStatusClass(activity.activityStatus)]">
                {{ activityStatus[activity.activityStatus] }}
              </span>
            </div>
          </div>
        </div>
      </section>

      <Alert v-if="missingImportSql" class="ticket-sql-unavailable" type="warning" show-icon>
        {{ $t('imp-detail-missing') }}
      </Alert>
      <section v-else-if="showTicketSql" class="page-section ticket-sql-section">
        <div class="ticket-sql-toolbar">
          <div class="ticket-sql-toolbar__meta">
            <div class="page-section__title">{{ $t('gong-dan-nei-rong') }}</div>
            <span v-if="ticketDetail.contentType === 'ATTACHMENT'" class="ticket-sql-file">
              <Icon type="ios-document-outline" />
              <span>{{ $t('ticket-sql-attachment') }}</span>
              <span class="ticket-sql-file__name">{{ ticketDetail.attachmentFileName }}</span>
              <span v-if="ticketDetail.importFormat && ticketDetail.importFormat !== 'SQL'" class="ticket-sql-file__origin">
                {{ $t('imp-detail-converted', { format: ticketDetail.importFormat }) }}
              </span>
              <span>{{ formatFileSize(ticketDetail.attachmentFileSize || 0) }}</span>
            </span>
            <span v-if="ticketDetail.ticketMessage" class="parse-error-msgContent">{{ ticketDetail.ticketMessage }}</span>
          </div>
          <div class="ticket-sql-toolbar__actions table-row-actions">
            <Button type="text" :disabled="!ticketSqlContentInitialized" @click="handleShowTicketContentModal">
              <Icon aria-hidden="true" type="ios-eye-outline" />
              {{ $t('ticket-view-content') }}
            </Button>
            <Button type="text" :loading="sqlContentAction === 'copy'" @click="handleCopyTicketSql">
              <Icon aria-hidden="true" type="ios-copy-outline" />
              {{ $t('fu-zhi') }}
            </Button>
            <Button type="text" :loading="sqlContentAction === 'download'" @click="handleDownloadTicketSql">
              <Icon aria-hidden="true" type="ios-download-outline" />
              {{ $t('xia-zai') }}
            </Button>
          </div>
        </div>
        <read-only-editor
          :text="ticketSqlContent"
          :key="ticketDetail.attachmentId || 'ticket-sql-content'"
          :ds-type="ticketDetail.dataSourceType"
          :wrap-lines="ticketSqlWrap"
          @reach-bottom="loadNextTicketSqlContent"
        />
        <Alert v-if="ticketSqlLoadFailed" type="error" show-icon>
          {{ $t('imp-detail-load-failed') }}
          <Button type="text" @click="loadTicketSqlContent(ticketSqlContentInitialized)">{{ $t('zhong-shi') }}</Button>
        </Alert>
      </section>
      <section v-if="ticketType === 'DATA_SOURCE_AUTH'" class="page-section ticket-auth-section">
        <div class="page-section__title">{{ $t('gong-dan-nei-rong') }}</div>
        <div v-if="formattedAuths.length" class="ticket-auth-list">
          <article v-for="authItem in formattedAuths" :key="authItem.resId" class="ticket-auth-record">
            <div class="ticket-auth-record__meta">
              <div class="ticket-auth-record__field">
                <span>{{ $t('shu-ju-yuan-shi-li') }}</span>
                <strong class="ticket-auth-record__datasource">
                  <DataSourceIcon :type="authItem.dataSourceType || 'DataBase'" size="22px" leftMargin="0" />
                  <span class="ticket-auth-record__datasource-info">
                    <span class="ticket-auth-record__datasource-name">{{ authItem.resDesc }}</span>
                    <span class="ticket-auth-record__datasource-id">{{ authItem.resInstId }}</span>
                  </span>
                </strong>
              </div>
              <div class="ticket-auth-record__field">
                <span>{{ $t('zi-yuan-lu-jing') }}</span>
                <strong>{{ authItem.resPaths }}</strong>
              </div>
              <div class="ticket-auth-record__field">
                <span>{{ $t('sheng-xiao-shi-jian') }}</span>
                <strong>{{ authItem.effectiveTime }}</strong>
              </div>
            </div>
            <div class="ticket-auth-record__permissions">
              <span class="ticket-auth-record__permissions-title">{{ $t('quan-xian-lie-biao') }}</span>
              <div class="ticket-auth-labels">
                <span v-for="(label, index) in authItem.authLabels" :key="index" class="ticket-auth-label">{{ label }}</span>
                <span v-if="!authItem.authLabels.length">-</span>
              </div>
            </div>
          </article>
        </div>
        <div v-else class="ticket-auth-empty">
          <span class="ticket-auth-empty__icon"><Icon type="ios-key-outline" /></span>
          <span>{{ $t('ticket-auth-empty') }}</span>
        </div>
      </section>
    </div>
    <CCModal v-model="showProcessorsModal" :title="$t('chu-li-ren')" :width="480">
      <ul class="ticket-processors__list">
        <li v-for="(name, index) in processorNames" :key="index" class="ticket-processors__person" :title="name">{{ name }}</li>
      </ul>
      <template #footer>
        <Button @click="showProcessorsModal = false">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="showApprovalModal" :title="$t('shen-pi')" :closable="false">
      <Form class="ticket-approval-form">
        <FormItem :label="$t('yi-jian')">
          <RadioGroup v-model="approvalData.rejected">
            <Radio label="false">{{ $t('tong-yi') }}</Radio>
            <Radio label="true">{{ $t('ju-jue') }}</Radio>
          </RadioGroup>
        </FormItem>
        <FormItem :label="$t('li-you')">
          <Input type="textarea" v-model="approvalData.comment"></Input>
        </FormItem>
      </Form>
      <template #footer>
        <Button @click="handleApproval" type="primary">{{ $t('ti-jiao') }}</Button>
        <Button @click="handleCloseModal">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="showCancelTicketModal" :title="$t('che-xiao-gong-dan-que-ren')">
      <p>{{ $t('gong-dan-che-xiao-hou-bu-ke-hui-fu-que-ren-yao-che-xiao-gai-gong-dan-ma') }}</p>
      <template #footer>
        <Button type="primary" @click="cancelTicket">{{ $t('que-ding') }}</Button>
        <Button @click="handleCloseModal">{{ $t('qu-xiao') }}</Button>
      </template>
    </CCModal>
    <CCModal
      v-model="showTicketContentModal"
      :title="ticketDetail.attachmentFileName || $t('gong-dan-nei-rong')"
      :width="narrowViewport ? '96vw' : '80vw'"
      centered
      :draggable="false"
      class="responsive-sql-modal"
    >
      <read-only-editor
        :text="ticketSqlContent"
        key="ticket-sql-content-modal"
        :wrap-lines="ticketSqlWrap"
        :max-height="500"
        :ds-type="ticketDetail.dataSourceType"
        @reach-bottom="loadNextTicketSqlContent"
      />
      <template #footer>
        <Button v-if="ticketSqlLoadFailed" @click="loadTicketSqlContent(ticketSqlContentInitialized)">
          {{ $t('zhong-shi') }}
        </Button>
        <Button type="primary" :loading="sqlContentAction === 'copy'" @click="handleCopyTicketSql">
          <Icon aria-hidden="true" type="ios-copy-outline" />
          {{ $t('fu-zhi') }}
        </Button>
        <Button :loading="sqlContentAction === 'download'" @click="handleDownloadTicketSql">
          <Icon aria-hidden="true" type="ios-download-outline" />
          {{ $t('xia-zai') }}
        </Button>
        <Button @click="handleCloseModal">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal :title="$t('ti-shi')" v-model="showCloseTicketModal" @on-ok="closeTicket" @on-cancel="handleCloseModal">
      {{ $t('que-ding-yao-guan-bi-gong-dan-ma') }}
      <template #footer>
        <Button type="primary" @click="closeTicket">{{ $t('que-ding') }}</Button>
        <Button @click="handleCloseModal">{{ $t('qu-xiao') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="showAiDetailModal" :title="$t('ticket-analysis-ai-detail-title')" :width="1040" @on-cancel="handleCloseModal">
      <Table v-if="activeAiSqlGroup" :columns="aiDetailTableColumns()" :data="activeAiSqlGroup.findings" border size="small">
        <template #severity="{ row }">
          <span :class="['ai-severity-pill', `is-${(row.severity || 'info').toLowerCase()}`]">
            {{ aiSeverityText(row.severity) }}
          </span>
        </template>
        <template #category="{ row }">
          <span class="ai-table-category">{{ aiCategoryText(row.category) || '--' }}</span>
        </template>
        <template #title="{ row }">
          <span class="ai-table-title">{{ row.title || '--' }}</span>
        </template>
        <template #reason="{ row }">
          <span class="ai-table-diagnosis__reason">{{ row.reason || '--' }}</span>
        </template>
        <template #suggestion="{ row }">
          <div class="ai-table-suggestion">
            <div v-if="row.suggestion">{{ row.suggestion }}</div>
            <div v-if="row.suggestedSql" class="ai-table-suggestion__sql">
              <pre><code>{{ row.suggestedSql }}</code></pre>
              <Button size="small" type="text" class="ai-table-suggestion__copy" @click="copyText(row.suggestedSql)">
                {{ $t('fu-zhi') }}
              </Button>
            </div>
          </div>
        </template>
      </Table>
      <template #footer>
        <Button @click="handleCloseModal">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="showAiSqlModal" :title="$t('ticket-analysis-ai-col-sql')" :width="800" @on-cancel="handleCloseModal">
      <pre class="ai-sql-modal-content"><code>{{ activeAiSqlText }}</code></pre>
      <template #footer>
        <Button type="primary" @click="copyText(activeAiSqlText)">{{ $t('fu-zhi-sql') }}</Button>
        <Button @click="handleCloseModal">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="showAutoExecJobLogModal" :title="$t('ticket-execution-scheduling-log')" @ok="handleCloseModal" :width="800">
      <Table :columns="autoExecJobLogColumns" :data="autoExecJobLogList" border size="small" />
    </CCModal>
    <CCModal v-model="showAutoExecTaskLogModal" :title="$t('ticket-execution-action-log')" @ok="handleCloseModal" :width="800">
      <Table :columns="autoExecJobLogColumns" :data="autoExecTaskLogList" border size="small" />
    </CCModal>
    <CCModal v-model="showAutoExecTaskSQLModal" :title="$t('sql-yu-ju')" width="80vw" centered :draggable="false" class="responsive-sql-modal">
      <div class="responsive-sql-modal-editor">
        <read-only-editor :text="selectedAutoExecTaskSql" key="auto-exec-task-sql" :ds-type="ticketDetail.dataSourceType" />
      </div>
      <template #footer>
        <Button :disabled="!canViewPreviousAutoExecTask || autoExecTaskSqlLoading" @click="handleSwitchAutoExecSQL(-1)">
          <Icon type="ios-arrow-back" />
          {{ $t('ticket-previous-item') }}
        </Button>
        <Button :disabled="!canViewNextAutoExecTask || autoExecTaskSqlLoading" @click="handleSwitchAutoExecSQL(1)">
          {{ $t('ticket-next-item') }}
          <Icon type="ios-arrow-forward" />
        </Button>
        <Button type="primary" @click="copyText(selectedAutoExecTaskSql)">{{ $t('fu-zhi-sql') }}</Button>
        <Button @click="handleCloseModal">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="showRetryAutoExecJobModal" :title="$t('zhong-shi')" @ok="handleRetryAutoExecJob">
      {{ $t('jiang-zhong-xin-zhi-hang-yi-shi-bai-dai-zhi-hang-hui-gun-he-dai-que-ren-de-ren-wu') }}
    </CCModal>
    <CCModal v-model="showEndAutoExecJobModal" :title="$t('ticket-execution-action-terminate')" @ok="handleEndAutoExecJob">
      {{ $t('zhong-zhi-hou-jiang-wu-fa-zhi-hang-ren-wu-qie-hui-guan-bi-gong-dan') }}
    </CCModal>
    <CCModal v-model="showSkipAutoExecTaskModal" :title="$t('ticket-execution-action-skip')" @ok="handleSkipAutoExecTask">
      {{ $t('tiao-guo-hou-zhong-shi-ren-wu-shi-jiang-hui-tiao-guo-gai-sql-zhi-hang') }}
    </CCModal>
    <CCModal v-model="showContinueSkipAutoExecTaskModal" :title="$t('qu-xiao-tiao-guo')" @ok="handleContinueAutoExecTask">
      {{ $t('qu-xiao-tiao-guo-hou-xia-ci-zhong-shi-ren-wu-shi-jiang-zhi-hang-gai-sql') }}
    </CCModal>
  </div>
</template>

<script>
import appLogger from '@/utils/logger';
import dayjs from '@/utils/dayjsSetup';
import { mapState } from 'vuex';
import { useMediaQuery } from '@vueuse/core';
import formatError from '@/services/formatError';
import errorQueue from '@/utils/errorQueue';
import cloudDmMark from '@/assets/logo-clouddm-mark.svg';
import { TICKET_PROCESS_STATUS } from '@/const';
import { APPROVAL_PARTICIPANT_TYPES, APPROVAL_TASK_STATUSES } from '@/views/system/approval/constant';
import ReadOnlyEditor from '@/components/editor/ReadOnlyEditor';
import copyMixin from '@/mixins/copyMixin';
import { hasLinkedRollbackBackup, rollbackStatuses, shouldRefreshRollback } from './rollbackBackup';
import { formatTime, isCk, isMongoDB, RULE_WARN_LEVEL } from '@/utils';
import {
  buildAutoExecExportDownloadUrl,
  EXPORT_FILE_STATUS_I18N_KEYS,
  formatExportFileSize,
  formatStatementProgress,
  triggerNativeExportDownload
} from './autoExecProgress';

const TICKET_AUTO_REFRESH_INTERVAL_MS = 5000;
const ROLLBACK_DETAIL_MAX_RETRIES = 2;
// Bound automatic refresh across all retries, including preparation failures.
const ROLLBACK_REFRESH_TIMEOUT_MS = 20 * 60 * 1000;
const TICKET_EXECUTING_REFRESH_INTERVAL_MS = 2000;
const TICKET_TERMINAL_STATUSES = new Set(['REJECTED', 'FINISHED', 'CLOSED', 'CANCELED', 'FAILED']);

const dmlExplainChange = (row) => ({
  actions: [...(row.actions || [])].sort(),
  subjects: [...(row.subjects || [])].sort()
});

const dmlExplainChangeKey = (row) => {
  const change = dmlExplainChange(row);
  return JSON.stringify([change.actions, change.subjects]);
};

const aggregateDmlExplainDetails = (details) => {
  const groups = new Map();
  details.forEach((row) => {
    const key = dmlExplainChangeKey(row);
    if (!groups.has(key)) {
      groups.set(key, {
        ...dmlExplainChange(row),
        details: []
      });
    }
    groups.get(key).details.push(row);
  });
  return [...groups.values()].map((group) => {
    const indices = [...new Set(group.details.map((row) => row.index))].sort((left, right) => left - right);
    const statementStartLines = [...new Set(group.details.map((row) => row.statementStartLine).filter((line) => line > 0))].sort(
      (left, right) => left - right
    );
    const statuses = [...new Set(group.details.map((row) => row.status).filter(Boolean))];
    const messages = [...new Set(group.details.map((row) => row.message).filter(Boolean))];
    const estimates = group.details.map((row) => row.estimatedAffectedRows);
    const allEstimated = estimates.every((value) => value != null);
    return {
      ...group,
      indices,
      statementStartLines,
      statementCount: indices.length,
      status: statuses.join(' / '),
      message: messages.join(' / '),
      estimatedAffectedRows: allEstimated ? estimates.reduce((total, value) => total + value, 0) : null
    };
  });
};

const EXECUTION_STAGE_ACTIVITY_TITLES = new Set(['EXECUTION_PREPARATION', 'EXECUTION_DISPATCH', 'EXECUTION_RUNNING']);

const AUTO_EXEC_JOB_STATUS_I18N_KEYS = {
  INIT: 'ticket-execution-waiting',
  WAIT_EXEC: 'ticket-execution-waiting',
  EXECUTING: 'ticket-execution-running',
  FAILED: 'ticket-execution-failed',
  PAUSE: 'ticket-execution-paused',
  PAUSING: 'ticket-execution-pausing',
  FINISH: 'ticket-execution-complete',
  TERMINATION: 'ticket-execution-terminated'
};

const AUTO_EXEC_TASK_STATUS_I18N_KEYS = {
  WAIT_EXEC: 'ticket-execution-waiting',
  EXECUTING: 'ticket-execution-running',
  WAIT_CONFIRM: 'ticket-execution-awaiting-confirmation',
  FAILED: 'ticket-execution-failed',
  FINISH: 'ticket-execution-complete',
  ROLLBACK: 'ticket-execution-rollback',
  CANCELED: 'ticket-execution-canceled'
};

const processorOverflowObservers = new WeakMap();
const processorOverflow = {
  mounted(el) {
    const update = () => {
      const summary = el.querySelector('.ticket-processors__summary');
      // Compare against the full row so the button itself cannot keep the row overflowing.
      el.classList.toggle('ticket-processors--overflow', summary.scrollWidth > el.clientWidth);
    };
    const observer = new ResizeObserver(update);
    observer.observe(el);
    processorOverflowObservers.set(el, { observer, update });
    update();
  },
  updated(el) {
    processorOverflowObservers.get(el).update();
  },
  beforeUnmount(el) {
    processorOverflowObservers.get(el).observer.disconnect();
    processorOverflowObservers.delete(el);
  }
};

export default {
  name: 'TicketDetail',
  directives: { processorOverflow },
  components: {
    ReadOnlyEditor
  },
  mixins: [copyMixin],
  setup() {
    return { narrowViewport: useMediaQuery('(max-width: 767px)') };
  },
  data() {
    return {
      participantTypes: APPROVAL_PARTICIPANT_TYPES,
      approvalTaskStatuses: APPROVAL_TASK_STATUSES,
      cloudDmMark,
      showProcessorsModal: false,
      processorActivityIndex: null,
      autoExec: false,
      RULE_WARN_LEVEL,
      noPassedRuleList: [],
      analysisBehaviors: [],
      analysisSqlCount: null,
      analysisResultTab: 'BEHAVIOR_ANALYSIS',
      aiPage: 1,
      aiPageSize: 10,
      recognizedContentColumns: [
        {
          title: this.$t('zi-yuan-lei-xing'),
          slot: 'resourceType',
          width: 180
        },
        {
          title: this.$t('zi-yuan-lu-jing'),
          key: 'resourcePath'
        },
        {
          title: this.$t('cao-zuo'),
          slot: 'actions',
          width: 320
        }
      ],
      showCheckedOnlyError: false,
      showContinueSkipAutoExecTaskModal: false,
      showSkipAutoExecTaskModal: false,
      showEndAutoExecJobModal: false,
      showRetryAutoExecJobModal: false,
      showAutoExecTaskSQLModal: false,
      showAutoExecJobLogModal: false,
      showAutoExecTaskLogModal: false,
      autoExecJobLogColumns: [
        {
          title: this.$t('deng-ji'),
          key: 'logLevel',
          width: 100
        },
        {
          title: this.$t('shi-jian'),
          key: 'time',
          width: 200
        },
        {
          title: this.$t('nei-rong'),
          key: 'content'
        }
      ],
      autoExecJobLogList: [],
      autoExecTaskLogList: [],
      selectedAutoExecTask: {},
      selectedAutoExecTaskSql: '',
      autoExecTaskSqlLoading: false,
      autoExecTaskColumns: [],
      autoExecTaskColumnsWithTrans: [
        {
          title: this.$t('xu-hao'),
          key: 'executeOrder',
          width: 80
        },
        {
          title: this.$t('zhi-xing-ci-shu'),
          key: 'execCount',
          width: 100
        },
        {
          title: this.$t('ying-xiang-hang-shu'),
          key: 'affectLine',
          width: 100
        },
        // {
        //   title: '事务编号',
        //   key: 'transactionGroup',
        //   width: 100
        // },
        {
          title: this.$t('zhuang-tai'),
          slot: 'status',
          width: 100
        },
        {
          title: this.$t('sql-yu-ju'),
          key: 'execSql',
          ellipsis: true
        },
        {
          title: this.$t('cao-zuo'),
          width: 200,
          fixed: 'right',
          slot: 'action'
        }
      ],
      autoExecTaskColumnsWithoutTrans: [
        {
          title: this.$t('xu-hao'),
          key: 'executeOrder',
          width: 80
        },
        {
          title: this.$t('zhi-xing-ci-shu'),
          key: 'execCount',
          width: 100
        },
        {
          title: this.$t('ying-xiang-hang-shu'),
          key: 'affectLine',
          width: 100
        },
        {
          title: this.$t('zhuang-tai'),
          slot: 'status',
          width: 100
        },
        {
          title: this.$t('sql-yu-ju'),
          key: 'execSql',
          ellipsis: true
        },
        {
          title: this.$t('cao-zuo'),
          width: 200,
          fixed: 'right',
          slot: 'action'
        }
      ],
      autoExecJobInfo: {},
      autoExecProgress: null,
      autoExecExportFiles: [],
      autoExecExportCanDownload: false,
      autoExecExportFilesLoaded: false,
      autoExecLoadSeq: 0,
      autoExecTaskList: [],
      page: 1,
      pageSize: 10,
      total: 0,
      showCloseTicketModal: false,
      activeSqlTab: 'raw',
      executionConfigExpanded: true,
      showManualExecuteModal: false,
      rollbackBackup: {},
      rollbackRequestId: 0,
      rollbackDetailFailures: 0,
      rollbackRefreshDeadline: null,
      rollbackRefreshTimedOut: false,
      showTicketContentModal: false,
      showAiDetailModal: false,
      activeAiSqlGroup: null,
      showAiSqlModal: false,
      activeAiSqlText: '',
      sqlContentAction: '',
      showApprovalModal: false,
      approvalData: {
        rejected: 'false',
        comment: ''
      },
      taskList: [],
      startId: 0,
      exportJobList: [],
      preStartIds: [],
      ticketId: 0,
      ticketDetail: {},
      ticketSqlContent: '',
      ticketSqlTotalLines: 1,
      ticketSqlNextStartLine: 1,
      ticketSqlLoadingMore: false,
      ticketSqlContentInitialized: false,
      ticketSqlLoadFailed: false,
      ticketAutoRefreshActive: false,
      ticketAutoRefreshTimer: null,
      analysisResultsExpanded: false,
      expandedApprovalStepKeys: [],
      taskExecutionExpanded: true,
      durationNow: Date.now(),
      durationTimer: null,
      TICKET_PROCESS_STATUS,
      loading: false,
      confirmSubmitting: false,
      confirmInfo: {
        autoExecConfig: {}
      },
      autoExecuteRule: {},
      showCancelTicketModal: false,
      selectedStepKey: '',
      ticketStepManuallySelected: false,
      activityStatus: {
        NEW: this.$t('chu-shi-hua'),
        RUNNING: this.$t('deng-dai-shen-pi'),
        CANCELED: this.$t('yi-qu-xiao'),
        COMPLETED: this.$t('yi-tong-guo'),
        REFUSE: this.$t('yi-ju-jue')
      },
      thirdPartyName: {
        DingTalk: this.$t('ding-ding-shen-pi'),
        Feishu: this.$t('fei-shu-shen-pi'),
        Wechat: this.$t('wei-xin-shen-pi')
      },
      ticketType: '',
      authList: []
    };
  },
  created() {
    this.exportDownloadCleanups = new Set();
    this.sqlRequests = new AbortController();
  },
  async mounted() {
    this.ticketId = this.$route.params.id;
    this.ticketAutoRefreshActive = true;
    await this.getTicketDetail('init');
    if (!this.ticketAutoRefreshActive) return;
    this.scheduleTicketAutoRefresh();
    this.durationTimer = window.setInterval(() => {
      this.durationNow = Date.now();
    }, 1000);
  },
  beforeUnmount() {
    this.stopTicketAutoRefresh();
    this.sqlRequests.abort();
    if (this.exportDownloadCleanups) {
      [...this.exportDownloadCleanups].forEach((cleanup) => cleanup());
      this.exportDownloadCleanups.clear();
    }
    if (this.durationTimer) {
      window.clearInterval(this.durationTimer);
    }
  },
  computed: {
    showRollbackBackup() {
      const { pluginAvailable, enabled, supported } = this.rollbackBackup;
      return Boolean(
        !this.isExportTicket && this.confirmInfo.autoExecConfig?.autoExecType !== 'MANUAL_EXEC' && pluginAvailable && enabled && supported
      );
    },
    rollbackStatus() {
      return rollbackStatuses[this.rollbackBackup.status];
    },
    hasLinkedBackup() {
      return hasLinkedRollbackBackup(this.rollbackBackup);
    },
    linkedBackupRoute() {
      const keyword = this.rollbackBackup.ticketBizId || this.ticketDetail.bizId || String(this.ticketId);
      return { path: '/data-access/backups', query: { keyword } };
    },
    linkedBackupText() {
      return this.rollbackBackup.id != null
        ? this.$t('data-rollback.backup-file-link', [this.rollbackBackup.id])
        : this.$t('data-rollback.view-backup');
    },
    canConfirmExecution() {
      return !this.sqlRetryBlocked && this.ticketDetail.canExecute;
    },
    sqlRetryBlocked() {
      return Boolean(this.rollbackStatus?.blockRetry);
    },
    visibleAutoExecTaskColumns() {
      if (!this.autoExecTaskList.some((task) => task.sourceLine > 0)) {
        return this.autoExecTaskColumns;
      }
      const columns = [...this.autoExecTaskColumns];
      columns.splice(1, 0, { title: this.$t('hang-hao'), key: 'sourceLine', width: 100 });
      return columns;
    },
    ...mapState(['userInfo', 'myAuth', 'dmGlobalSetting', 'globalSetting']),
    ticketProgressSteps() {
      const steps = [
        {
          key: 'CREATE',
          title: this.$t('chuang-jian'),
          time: this.ticketDetail.gmtCreate,
          startTime: this.ticketDetail.gmtCreate,
          handler: this.ticketDetail.userName,
          handlers: this.ticketDetail.userName ? [this.ticketDetail.userName] : [],
          statusText: this.TICKET_PROCESS_STATUS.FINISH,
          statusClass: 'finished',
          state: 'finished',
          icon: 'md-checkmark',
          stage: 'CREATE',
          activities: []
        }
      ];
      const processes = this.ticketDetail.ticketProcessVOList || [];
      let activeFound = TICKET_TERMINAL_STATUSES.has(this.ticketDetail.ticketStatus);
      let flowStopped = false;
      processes.forEach((process) => {
        let state = 'pending';
        let icon = 'md-time';
        if (flowStopped || process.ticketProcessStatus === 'CLOSED') {
          state = 'canceled';
          icon = 'md-remove';
          flowStopped = true;
        } else if (process.ticketProcessStatus === 'FINISH') {
          state = 'finished';
          icon = 'md-checkmark';
        } else if (['REJECT', 'FAIL'].includes(process.ticketProcessStatus)) {
          state = 'failed';
          icon = 'md-close';
          activeFound = true;
          flowStopped = true;
        } else if (!activeFound) {
          state = 'active';
          icon = 'md-time';
          activeFound = true;
        }

        let statusText = this.TICKET_PROCESS_STATUS[process.ticketProcessStatus] || '-';
        if (state === 'canceled') {
          statusText = this.$t('yi-guan-bi');
        } else if (process.ticketStage === 'EXPLAIN' && state !== 'finished') {
          statusText = this.analysisProcessStatusText;
        }

        if (state === 'active' && process.ticketStage === 'APPROVAL') {
          statusText = this.$t('deng-dai-shen-pi');
        }

        let startTime = process.gmtCreate;
        const activityStartTimes = (process.activityList || []).map((activity) => activity.startTime).filter(Boolean);
        if (activityStartTimes.length) {
          startTime = activityStartTimes[0];
        }

        const unhandled = ['pending', 'canceled'].includes(state);
        steps.push({
          key: String(process.ticketProcessId),
          title: process.ticketStageTitle,
          time: state === 'canceled' ? '' : process.finishTime || startTime,
          startTime: state === 'canceled' ? '' : startTime,
          handler: unhandled ? '' : process.execUserName,
          handlers: unhandled ? [] : process.execUserNameList || [],
          statusText,
          statusClass: state === 'pending' ? 'init' : state,
          state,
          icon,
          stage: process.ticketStage,
          activities: process.activityList || [],
          process
        });
      });
      return steps;
    },
    approvalProgressSteps() {
      if (this.selectedTicketStep.stage !== 'APPROVAL' || this.ticketDetail.approType !== 'Internal') {
        return [];
      }

      const process = this.selectedTicketStep.process;
      if (process.activityList?.some((activity) => activity.approvalTasks?.length)) {
        return this.buildApprovalProgressSteps(process);
      }

      const statusMap = { FINISH: APPROVAL_TASK_STATUSES.APPROVED, REJECT: APPROVAL_TASK_STATUSES.REJECTED };
      const status = statusMap[process.ticketProcessStatus];
      return [
        {
          ...this.selectedTicketStep,
          title: this.$t('ticket-approval-team-unrecorded'),
          approvalTasks: this.selectedTicketStep.handlers.map((approverName) => ({
            approverName,
            status,
            finishTime: status ? process.finishTime : null,
            comment: status ? this.ticketDetail.approComment : ''
          }))
        }
      ];
    },
    activeApprovalStepKey() {
      return this.approvalProgressSteps.find((step) => step.state === 'active')?.key || '';
    },
    approvalTaskColumns() {
      return [
        { title: this.$t('ticket-approval-approver'), key: 'approverName', minWidth: 140 },
        { title: this.$t('ticket-approval-result'), slot: 'result', minWidth: 120 },
        { title: this.$t('ticket-approval-time'), slot: 'approvalTime', width: 190 },
        { title: this.$t('yi-jian'), slot: 'comment', minWidth: 240 },
        { title: this.$t('cao-zuo'), slot: 'approvalAction', width: 96 }
      ];
    },
    approvalCompletedCount() {
      return this.approvalProgressSteps.filter((step) => step.state === 'finished').length;
    },
    processorNames() {
      if (this.processorActivityIndex !== null) {
        return this.selectedTicketStep?.activities[this.processorActivityIndex]?.approvalUserList || [];
      }
      return this.selectedTicketStep?.handlers || [];
    },
    executionModeText() {
      const mode = this.confirmInfo.autoExecConfig.autoExecType;
      if (mode === 'MANUAL_EXEC') {
        return this.$t('yi-shou-dong-wan-cheng');
      }
      let text = this.$t('li-ji-zhi-xing');
      if (mode === 'SPECIFY_TIME') {
        text = this.$t('ding-shi-zhi-xing');
      }
      if (this.useOnlineDdl) {
        text = `${text} · ${this.$t('ticket-execution-ddl-type-online')}`;
      }
      return text;
    },
    onlineDdlAvailable() {
      return (
        !this.isExportTicket &&
        !this.isImportTicket &&
        !this.confirmInfo.autoExecConfig?.enableRollbackBackup &&
        ['DM_QUERY', 'DM_CHANGE'].includes(this.ticketDetail.approBiz) &&
        ['MySQL', 'MariaDB'].includes(this.ticketDetail.dataSourceType) &&
        Boolean(this.globalSetting?.features?.FUNC_ONLINE_DDL_SUPPORT)
      );
    },
    useOnlineDdl() {
      const config = this.confirmInfo.autoExecConfig;
      return this.onlineDdlAvailable && config?.autoExecType !== 'MANUAL_EXEC' && config?.ddlExecType === 'ONLINE_DDL';
    },
    selectedTicketStep() {
      return this.ticketProgressSteps.find((step) => step.key === this.selectedStepKey) || this.ticketProgressSteps[0];
    },
    selectedTicketRejectionReason() {
      if (
        this.approvalProgressSteps.length ||
        this.selectedTicketStep?.stage !== 'APPROVAL' ||
        this.selectedTicketStep.process?.ticketProcessStatus !== 'REJECT'
      ) {
        return '';
      }
      return this.ticketDetail.approComment?.trim() || '';
    },
    formattedAuths() {
      return this.authList.map((authItem) => {
        const startTime = authItem.startTimeMs == null ? null : dayjs(authItem.startTimeMs).format('YYYY-MM-DD HH:mm:ss');
        const endTime = authItem.endTimeMs == null ? null : dayjs(authItem.endTimeMs).format('YYYY-MM-DD HH:mm:ss');
        let effectiveTime = this.$t('yong-jiu');
        if (startTime && endTime) {
          effectiveTime = `${startTime} - ${endTime}`;
        } else if (startTime) {
          effectiveTime = `${this.$t('cong-0')} ${startTime} ${this.$t('kai-shi-zhi-yong-jiu')}`;
        } else if (endTime) {
          effectiveTime = `${this.$t('cong-shen-pi-tong-guo-dao')} ${endTime} ${this.$t('jie-shu')}`;
        }
        return {
          resId: authItem.resId,
          resInstId: authItem.resInstId || String(authItem.resId),
          resDesc: authItem.resDesc || authItem.resInstId || String(authItem.resId),
          dataSourceType: authItem.dataSourceType,
          resPaths: `/${authItem.resPaths.join(' / ')}`,
          authLabels: authItem.authLabels,
          effectiveTime
        };
      });
    },
    recognizedBehaviorRows() {
      const behaviorItem = this.analysisItems.find((item) => item.activityTitle === 'BEHAVIOR_ANALYSIS');
      const behaviors = behaviorItem?.behaviors ?? this.analysisBehaviors;
      return [...behaviors]
        .map((behavior) => ({
          ...behavior,
          actionItems: Object.keys(behavior.actionCounts || {}).length
            ? Object.entries(behavior.actionCounts).map(([action, count]) => ({ action, count }))
            : [...(behavior.actions || [])].sort().map((action) => ({ action, count: null }))
        }))
        .sort((left, right) => {
          const typeCompare = (left.resourceType || '').localeCompare(right.resourceType || '');
          return typeCompare || (left.resourcePath || '').localeCompare(right.resourcePath || '');
        });
    },
    analysisProcess() {
      return (this.ticketDetail.ticketProcessVOList || []).find((item) => item.ticketStage === 'EXPLAIN');
    },
    analysisItems() {
      return [...(this.analysisProcess?.activityList || [])].sort(
        (left, right) => (left.displayOrder ?? Number.MAX_SAFE_INTEGER) - (right.displayOrder ?? Number.MAX_SAFE_INTEGER)
      );
    },
    analysisRuleResults() {
      const ruleItem = this.analysisItems.find((item) => item.activityTitle === 'SECURITY_RULE');
      return ruleItem?.ruleResults ?? this.noPassedRuleList;
    },
    analysisRunningCount() {
      return this.analysisItems.filter((item) => item.activityStatus === 'RUNNING').length;
    },
    aiGroupedFindings() {
      const aiItem = this.analysisItems.find((item) => item.activityTitle === 'AI_ANALYSIS');
      return aiItem ? this.groupedAiFindings(aiItem) : [];
    },
    aiPageFindings() {
      const start = (this.aiPage - 1) * this.aiPageSize;
      return this.aiGroupedFindings.slice(start, start + this.aiPageSize);
    },
    hasBlockingAnalysisFailure() {
      return this.analysisItems.some((item) => item.activityStatus === 'REFUSE' && item.activityTitle !== 'AI_ANALYSIS');
    },
    analysisProcessStatusText() {
      if (
        this.analysisItems.length > 0 &&
        this.analysisItems.every(
          (item) => item.activityStatus === 'COMPLETED' || (item.activityTitle === 'AI_ANALYSIS' && item.activityStatus === 'REFUSE')
        )
      ) {
        return this.$t('ticket-analysis-complete');
      }
      if (this.analysisRunningCount > 0) {
        return this.$t('ticket-analysis-running-count', { count: this.analysisRunningCount });
      }
      if (this.hasBlockingAnalysisFailure) {
        return this.$t('ticket-analysis-failed');
      }
      return this.$t('ticket-analysis-waiting');
    },
    hasError() {
      return this.analysisRuleResults.some((rule) => rule.ruleLevel !== 'SUGGEST');
    },
    selectedAutoExecTaskIndex() {
      return this.autoExecTaskList.findIndex((task) => task.taskId === this.selectedAutoExecTask.taskId);
    },
    canViewPreviousAutoExecTask() {
      if (this.selectedAutoExecTaskIndex < 0) {
        return false;
      }
      return (this.page - 1) * this.pageSize + this.selectedAutoExecTaskIndex > 0;
    },
    canViewNextAutoExecTask() {
      if (this.selectedAutoExecTaskIndex < 0) {
        return false;
      }
      return (this.page - 1) * this.pageSize + this.selectedAutoExecTaskIndex < this.total - 1;
    },
    showTicketSql() {
      return ['DM_QUERY', 'DM_CHANGE'].includes(this.ticketDetail.approBiz);
    },
    isImportTicket() {
      return this.ticketDetail.purpose === 'IMPORT';
    },
    missingImportSql() {
      return this.isImportTicket && !this.ticketDetail.attachmentFileName;
    },
    ticketSqlHasMore() {
      return this.ticketSqlContentInitialized && this.ticketSqlNextStartLine <= this.ticketSqlTotalLines;
    },
    ticketSqlWrap() {
      if (this.ticketDetail.contentType === 'ATTACHMENT') return this.narrowViewport;
      return undefined;
    },
    isExportTicket() {
      return this.ticketDetail.approBiz === 'DM_QUERY' && this.ticketDetail.purpose === 'EXPORT';
    },
    effectiveAutoExecTaskColumns() {
      if (this.isExportTicket) {
        return [
          {
            title: this.$t('xu-hao'),
            key: 'executeOrder',
            width: 72
          },
          {
            title: this.$t('zhuang-tai'),
            slot: 'status',
            width: 112
          },
          {
            title: this.$t('ticket-export-file-column'),
            slot: 'exportFile',
            minWidth: 320
          },
          {
            title: this.$t('sql-yu-ju'),
            key: 'execSql',
            minWidth: 180,
            ellipsis: true
          },
          {
            title: this.$t('zhi-xing-ci-shu'),
            key: 'execCount',
            width: 90
          },
          {
            title: this.$t('cao-zuo'),
            width: 240,
            fixed: 'right',
            slot: 'action'
          }
        ];
      }
      return this.visibleAutoExecTaskColumns;
    },
    exportFileByTaskId() {
      const map = {};
      this.autoExecExportFiles.forEach((file) => {
        if (file && file.taskId != null) {
          map[file.taskId] = file;
        }
      });
      return map;
    },
    currentStatementProgress() {
      if (!this.autoExecProgress || !this.autoExecProgress.currentTask) {
        return null;
      }
      return formatStatementProgress(this.autoExecProgress.currentTask, this.$t.bind(this));
    },
    isOnlineDdlJob() {
      return this.autoExecJobInfo?.ddlExecType === 'ONLINE_DDL';
    },
    showAutoExecProgressStrip() {
      if (this.isOnlineDdlJob) {
        return false;
      }
      if (this.currentStatementProgress) {
        return true;
      }
      if (this.autoExecProgress && this.autoExecProgress.totalTaskCount > 0) {
        return true;
      }
      return this.isExportTicket && this.autoExecExportFilesLoaded && !this.autoExecExportCanDownload;
    },
    executionStageActivities() {
      const activities = (this.selectedTicketStep && this.selectedTicketStep.activities) || [];
      return activities.filter((activity) => EXECUTION_STAGE_ACTIVITY_TITLES.has(activity.activityTitle));
    }
  },
  watch: {
    rollbackBackup(backup) {
      if (TICKET_TERMINAL_STATUSES.has(this.ticketDetail.ticketStatus) && (!this.ticketAutoRefreshTimer || !shouldRefreshRollback(backup))) {
        this.scheduleTicketAutoRefresh();
      }
    },
    'ticketDetail.canExecute'(canExecute) {
      if (canExecute) {
        this.resetExecutionConfig();
        this.executionConfigExpanded = true;
      }
    },
    activeApprovalStepKey: {
      immediate: true,
      handler(key) {
        this.expandedApprovalStepKeys = key ? [key] : [];
      }
    },
    selectedStepKey() {
      this.showProcessorsModal = false;
      this.$nextTick(() => {
        this.$el.querySelector('.ticket-progress-step.is-selected')?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
      });
    },
    'aiGroupedFindings.length'(total) {
      this.aiPage = Math.min(this.aiPage, Math.max(1, Math.ceil(total / this.aiPageSize)));
    },
    analysisItems(items) {
      if (!items.some((item) => item.activityTitle === this.analysisResultTab)) {
        this.analysisResultTab = items[0]?.activityTitle || '';
      }
    }
  },
  methods: {
    formatTime,
    isCk,
    isMongoDB,
    autoExecJobStatusText(status) {
      const key = AUTO_EXEC_JOB_STATUS_I18N_KEYS[status];
      return key ? this.$t(key) : status || '-';
    },
    autoExecTaskStatusText(status) {
      const key = AUTO_EXEC_TASK_STATUS_I18N_KEYS[status];
      return key ? this.$t(key) : status || '-';
    },
    executionStageIcon(type) {
      if (type === 'EXECUTION_PREPARATION') {
        return 'ios-build-outline';
      }
      if (type === 'EXECUTION_DISPATCH') {
        return 'ios-send-outline';
      }
      return 'ios-play-outline';
    },
    executionStageTitle(type) {
      if (type === 'EXECUTION_PREPARATION') {
        return this.$t('ticket-execution-preparation');
      }
      if (type === 'EXECUTION_DISPATCH') {
        return this.$t('ticket-execution-dispatch');
      }
      if (type === 'EXECUTION_RUNNING') {
        return this.$t('ticket-execution-running');
      }
      return type || '-';
    },
    executionStageStatusText(status) {
      if (status === 'RUNNING') {
        return this.$t('ticket-execution-processing');
      }
      if (status === 'COMPLETED') {
        return this.$t('ticket-execution-complete');
      }
      if (status === 'REFUSE') {
        return this.$t('ticket-execution-failed');
      }
      if (status === 'CANCELED') {
        return this.$t('ticket-execution-canceled');
      }
      return this.$t('ticket-execution-waiting');
    },
    executionStageProgressText(activity) {
      if (!activity) {
        return '-';
      }
      if (activity.activityStatus === 'REFUSE') {
        return activity.remark || this.$t('ticket-execution-failed');
      }
      if (activity.activityTitle === 'EXECUTION_PREPARATION') {
        if (activity.processedCount != null && activity.statementCount != null) {
          let percentage = 0;
          if (activity.statementCount > 0) {
            percentage = Math.min(100, Math.floor((activity.processedCount * 100) / activity.statementCount));
          }
          return this.$t('ticket-execution-preparation-progress', {
            processed: activity.processedCount,
            total: activity.statementCount,
            percentage
          });
        }
        return this.executionStageStatusText(activity.activityStatus);
      }
      if (activity.activityTitle === 'EXECUTION_DISPATCH') {
        if (activity.activityStatus === 'RUNNING') {
          return this.$t('ticket-execution-dispatching');
        }
        if (activity.activityStatus === 'COMPLETED') {
          return this.$t('ticket-execution-dispatched');
        }
        return this.executionStageStatusText(activity.activityStatus);
      }
      if (activity.activityTitle === 'EXECUTION_RUNNING') {
        if (activity.activityStatus === 'RUNNING') {
          return this.$t('ticket-execution-sidecar-running');
        }
        if (activity.activityStatus === 'COMPLETED') {
          return this.$t('ticket-execution-finished');
        }
        return this.executionStageStatusText(activity.activityStatus);
      }
      return '-';
    },
    exportFileStatusText(status) {
      const key = EXPORT_FILE_STATUS_I18N_KEYS[status];
      if (key) {
        return this.$t(key);
      }
      return status || '-';
    },
    exportFileFormatLabel(format) {
      if (!format) {
        return '-';
      }
      const key = `ticket-export-format.${format}`;
      if (this.$te(key)) {
        return this.$t(key);
      }
      return format;
    },
    exportFileForTask(task) {
      if (!task || task.taskId == null) {
        return null;
      }
      return this.exportFileByTaskId[task.taskId] || null;
    },
    exportFileDownloadUrl(fileId) {
      return buildAutoExecExportDownloadUrl(this.ticketId, fileId);
    },
    handleExportFileDownload(event, file) {
      if (!file || !file.downloadable) {
        event.preventDefault();
        return;
      }
      if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) {
        return;
      }
      const url = this.exportFileDownloadUrl(file.fileId);
      const targetOrigin = new URL(url, window.location.origin).origin;
      if (targetOrigin !== window.location.origin) {
        return;
      }
      event.preventDefault();
      const cleanup = triggerNativeExportDownload(url, {
        onCleanup: (fn) => {
          this.exportDownloadCleanups.delete(fn);
        },
        onError: (errorInfo) => {
          if (errorInfo.unauthorized) {
            if (this.$route.name !== 'Login') {
              this.$router.push({ name: 'Login' });
            }
            return;
          }
          const message = errorInfo.message || this.$t('ticket-export-download-failed');
          this.$Message.error(message);
          if (errorInfo.shouldRefresh) {
            this.loadAutoExecExecutionData({ modal: false });
          }
        }
      });
      this.exportDownloadCleanups.add(cleanup);
    },
    taskStatementProgress(task) {
      if (!task || task.status !== 'EXECUTING') {
        return null;
      }
      const current = this.autoExecProgress && this.autoExecProgress.currentTask;
      if (!current || current.taskId !== task.taskId) {
        return null;
      }
      return formatStatementProgress(current, this.$t.bind(this));
    },
    taskStatementProgressText(task) {
      const progress = this.taskStatementProgress(task);
      if (!progress) {
        return '';
      }
      if (progress.detailText) {
        return `${progress.phaseLabel} · ${progress.detailText}`;
      }
      return progress.phaseLabel;
    },
    formatResourcePath(targetInfo) {
      if (!targetInfo) {
        return '-';
      }
      return targetInfo.replace(/^\/+/, '');
    },
    buildApprovalProgressSteps(process) {
      const stateMap = { NEW: 'pending', RUNNING: 'active', COMPLETED: 'finished', REFUSE: 'failed', CANCELED: 'canceled' };
      return process.activityList.map((activity) => {
        const state = stateMap[activity.activityStatus];
        let statusText = this.activityStatus[activity.activityStatus];
        if (state === 'pending') {
          statusText = this.$t('approval-task-WAITING');
        }
        let title = activity.teamName;
        if (activity.approverType === APPROVAL_PARTICIPANT_TYPES.PERSON) {
          title = activity.approvalTasks[0].approverName;
        }

        return {
          key: `${process.ticketProcessId}:${activity.processActivityId}`,
          title,
          statusText,
          statusClass: state === 'pending' ? 'init' : state,
          state,
          approvalActivity: activity,
          approvalTasks: activity.approvalTasks
        };
      });
    },
    selectTicketStep(step) {
      this.ticketStepManuallySelected = true;
      this.selectedStepKey = step.key;
    },
    toggleApprovalStep(key) {
      const index = this.expandedApprovalStepKeys.indexOf(key);
      if (index === -1) {
        this.expandedApprovalStepKeys.push(key);
      } else {
        this.expandedApprovalStepKeys.splice(index, 1);
      }
    },
    isAnalysisResultExpanded(activityTitle) {
      return this.analysisResultsExpanded && this.analysisResultTab === activityTitle;
    },
    toggleAnalysisResult(activityTitle) {
      if (this.isAnalysisResultExpanded(activityTitle)) {
        this.analysisResultsExpanded = false;
        return;
      }
      this.analysisResultTab = activityTitle;
      this.analysisResultsExpanded = true;
    },
    behaviorStatementCount(item) {
      return item.statementCount ?? this.analysisSqlCount;
    },
    behaviorSummaryText(item) {
      const values = {
        statementCount: this.behaviorStatementCount(item) || 0,
        objectCount: this.recognizedBehaviorRows.length,
        behaviorCount: item.behaviorCount || 0
      };
      return item.behaviorCount == null
        ? this.$t('ticket-analysis-behavior-summary-legacy', values)
        : this.$t('ticket-analysis-behavior-summary', values);
    },
    dmlExplainTableColumns() {
      let statementCountTitle = this.$t('ticket-analysis-dml-explain-statement-count');
      const maxStatements = this.dmGlobalSetting.approvalExplainMaxSize;
      if (maxStatements > 0) {
        statementCountTitle = this.$t('ticket-analysis-dml-explain-statement-count-with-limit', {
          count: maxStatements
        });
      }
      return [
        {
          title: this.$t('ticket-analysis-dml-explain-rows'),
          slot: 'estimatedAffectedRows',
          width: 150
        },
        {
          title: this.$t('ticket-analysis-dml-explain-actions'),
          slot: 'actions',
          width: 180
        },
        {
          title: this.$t('ticket-analysis-dml-explain-subjects'),
          slot: 'subjects'
        },
        {
          title: statementCountTitle,
          slot: 'statementCount',
          width: 320
        },
        {
          title: this.$t('shuo-ming'),
          slot: 'description',
          width: 220
        }
      ];
    },
    analysisSummaryText(item) {
      if (item.activityTitle === 'BEHAVIOR_ANALYSIS' && item.activityStatus === 'COMPLETED') {
        return this.behaviorSummaryText(item);
      }
      if (item.activityTitle === 'DML_EXPLAIN' && item.activityStatus === 'COMPLETED') {
        return this.dmlExplainDetailText(item);
      }
      if (item.activityTitle === 'AI_ANALYSIS' && item.activityStatus === 'COMPLETED') {
        return this.aiAnalysisSummaryText(item);
      }
      return this.analysisResultText(item);
    },
    analysisTypeIcon(type) {
      if (type === 'SECURITY_RULE') {
        return 'ios-lock-outline';
      }
      if (type === 'AI_ANALYSIS') {
        return 'ios-bulb-outline';
      }
      return 'ios-search';
    },
    aiAnalysisTableColumns() {
      return [
        {
          title: this.$t('ticket-analysis-ai-col-severity'),
          slot: 'severity',
          width: 72
        },
        {
          title: this.$t('ticket-analysis-ai-col-target'),
          slot: 'target',
          minWidth: 220
        },
        {
          title: this.$t('ticket-analysis-ai-col-sql'),
          slot: 'sql',
          minWidth: 220
        },
        {
          title: this.$t('ticket-analysis-ai-col-overall-diagnosis'),
          slot: 'overallDiagnosis',
          minWidth: 260
        },
        {
          title: this.$t('ticket-analysis-ai-col-action'),
          slot: 'action',
          width: 96,
          align: 'center'
        }
      ];
    },
    aiDetailTableColumns() {
      return [
        {
          title: this.$t('ticket-analysis-ai-col-severity'),
          slot: 'severity',
          width: 72
        },
        {
          title: this.$t('ticket-analysis-ai-col-category'),
          slot: 'category',
          width: 100
        },
        {
          title: this.$t('ticket-analysis-ai-col-title'),
          slot: 'title',
          width: 160
        },
        {
          title: this.$t('ticket-analysis-ai-col-diagnosis'),
          slot: 'reason',
          minWidth: 220
        },
        {
          title: this.$t('ticket-analysis-ai-suggestion'),
          slot: 'suggestion',
          minWidth: 280
        }
      ];
    },
    aiAnalysisSummaryText(item) {
      const findings = (item.aiFindings || []).length;
      const analyzed = item.aiAnalyzedStatements ?? 0;
      if (findings === 0) {
        return this.$t('ticket-analysis-ai-summary-clean', { analyzed });
      }
      return this.$t('ticket-analysis-ai-summary', {
        findings,
        analyzed
      });
    },
    aiSeverityText(severity) {
      const upper = (severity || 'INFO').toUpperCase();
      const keyMap = {
        HIGH: 'ticket-analysis-ai-severity-high',
        MEDIUM: 'ticket-analysis-ai-severity-medium',
        LOW: 'ticket-analysis-ai-severity-low',
        INFO: 'ticket-analysis-ai-severity-info'
      };
      return this.$t(keyMap[upper] || 'ticket-analysis-ai-severity-info');
    },
    aiCategoryText(category) {
      const upper = (category || '').toUpperCase();
      const keyMap = {
        PERFORMANCE: 'ticket-analysis-ai-category-performance',
        LOCK_RISK: 'ticket-analysis-ai-category-lock-risk',
        DATA_SAFETY: 'ticket-analysis-ai-category-data-safety',
        SCHEMA_CHANGE: 'ticket-analysis-ai-category-schema-change',
        INDEX_SUGGESTION: 'ticket-analysis-ai-category-index-suggestion',
        SYNTAX_LOGIC: 'ticket-analysis-ai-category-syntax-logic'
      };
      return keyMap[upper] ? this.$t(keyMap[upper]) : category;
    },
    aiTargetLines(targets) {
      if (!Array.isArray(targets) || !targets.length) {
        return ['--'];
      }
      const lines = [];
      targets.forEach((item) => {
        const parts = [item?.database, item?.schema, item?.table].filter(Boolean);
        if (parts.length) {
          lines.push(parts.join('.'));
        }
      });
      return lines.length ? lines : ['--'];
    },
    groupedAiFindings(item) {
      const rank = { HIGH: 0, MEDIUM: 1, LOW: 2, INFO: 3 };
      const rankOf = (severity) => rank[(severity || 'INFO').toUpperCase()] ?? 9;
      const groups = [];
      const groupMap = new Map();
      (item.aiFindings || []).forEach((finding) => {
        const key = finding.statementIndex != null ? `idx:${finding.statementIndex}` : `sql:${finding.sql || ''}`;
        let group = groupMap.get(key);
        if (!group) {
          group = {
            key,
            statementIndex: finding.statementIndex,
            sql: finding.sql || '',
            targets: [],
            targetKeys: new Set(),
            severity: finding.severity || 'INFO',
            findings: []
          };
          groupMap.set(key, group);
          groups.push(group);
        }
        if (!group.sql && finding.sql) {
          group.sql = finding.sql;
        }
        if (Array.isArray(finding.targets)) {
          finding.targets.forEach((target) => {
            if (!target) {
              return;
            }
            const tKey = `${target.database || ''}|${target.schema || ''}|${target.table || ''}`;
            if (!group.targetKeys.has(tKey)) {
              group.targetKeys.add(tKey);
              group.targets.push(target);
            }
          });
        }
        if (rankOf(finding.severity) < rankOf(group.severity)) {
          group.severity = finding.severity;
        }
        group.findings.push(finding);
      });
      groups.forEach((group) => {
        group.findings.sort((a, b) => rankOf(a.severity) - rankOf(b.severity));
      });
      return groups.sort((a, b) => {
        const diff = rankOf(a.severity) - rankOf(b.severity);
        if (diff !== 0) {
          return diff;
        }
        return (a.statementIndex ?? Number.MAX_SAFE_INTEGER) - (b.statementIndex ?? Number.MAX_SAFE_INTEGER);
      });
    },
    aiOverallDiagnosisText(group) {
      if (!group || !Array.isArray(group.findings) || !group.findings.length) {
        return '--';
      }
      if (group.findings.length === 1) {
        return group.findings[0]?.reason || group.findings[0]?.title || '--';
      }
      const sep = this.$i18n?.locale?.startsWith('zh') ? '、' : ', ';
      const titles = [...new Set(group.findings.map((f) => f?.title).filter(Boolean))].join(sep);
      return this.$t('ticket-analysis-ai-overall-summary', {
        count: group.findings.length,
        titles: titles || '--'
      });
    },
    handleShowAiDetailModal(group) {
      this.activeAiSqlGroup = group;
      this.showAiDetailModal = true;
    },
    formatAiSqlPreview(sql) {
      if (!sql) {
        return '--';
      }
      return sql.replace(/\s+/g, ' ').trim();
    },
    handleShowAiSqlModal(sql) {
      if (!sql) {
        return;
      }
      this.activeAiSqlText = sql;
      this.showAiSqlModal = true;
    },
    behaviorActionText(action) {
      return action.count == null ? action.action : this.$t('ticket-analysis-action-summary', action);
    },
    analysisTypeText(type) {
      const keyMap = {
        SQL_RECOGNITION: 'ticket-analysis-sql-recognition',
        BEHAVIOR_ANALYSIS: 'ticket-analysis-behavior',
        SECURITY_RULE: 'ticket-analysis-security-rule',
        DML_EXPLAIN: 'ticket-analysis-dml-explain',
        AI_ANALYSIS: 'ticket-analysis-ai'
      };
      return this.$t(keyMap[type] || type);
    },
    analysisStatusText(status) {
      const keyMap = {
        NEW: 'ticket-analysis-waiting',
        RUNNING: 'ticket-analysis-running',
        COMPLETED: 'ticket-analysis-complete',
        REFUSE: 'ticket-analysis-failed'
      };
      return this.$t(keyMap[status] || status);
    },
    analysisStatusClass(status) {
      const classMap = {
        NEW: 'init',
        RUNNING: 'running',
        COMPLETED: 'finished',
        REFUSE: 'failed',
        CANCELED: 'failed'
      };
      return `status-${classMap[status] || 'init'}`;
    },
    analysisResultText(item) {
      if (item.activityStatus === 'REFUSE') {
        return item.remark || this.$t('ticket-analysis-failed');
      }
      if (item.activityStatus === 'NEW') {
        return '--';
      }
      if (item.activityStatus === 'RUNNING') {
        if (item.totalBytes > 0 && item.processedBytes != null) {
          const percentage = Math.min(100, Math.floor((item.processedBytes * 100) / item.totalBytes));
          return this.$t('ticket-analysis-read-progress', {
            processed: this.formatFileSize(item.processedBytes),
            total: this.formatFileSize(item.totalBytes),
            percentage,
            count: item.processedCount || 0
          });
        }
        let progressText;
        if (item.totalCount > 0) {
          const processed = item.processedCount || 0;
          const percentage = Math.min(100, Math.floor((processed * 100) / item.totalCount));
          progressText = this.$t('ticket-analysis-count-progress', {
            processed,
            total: item.totalCount,
            percentage
          });
        } else {
          progressText =
            item.processedCount == null
              ? this.$t('ticket-analysis-running')
              : this.$t('ticket-analysis-processed-count', { count: item.processedCount });
        }
        const phaseKey = item.analysisPhase ? `ticket-analysis-phase-${item.analysisPhase}` : null;
        return phaseKey ? this.$t('ticket-analysis-phase-progress', { phase: this.$t(phaseKey), progress: progressText }) : progressText;
      }
      if (item.activityTitle === 'SQL_RECOGNITION' && item.statementCount != null) {
        return this.$t('ticket-analysis-sql-result', { count: item.statementCount });
      }
      if (item.activityTitle === 'BEHAVIOR_ANALYSIS' && item.objectCount != null) {
        return this.$t('ticket-analysis-behavior-summary-legacy', {
          statementCount: item.statementCount ?? this.analysisSqlCount ?? 0,
          objectCount: item.objectCount
        });
      }
      if (item.activityTitle === 'SECURITY_RULE' && item.ruleCount != null) {
        return item.ruleCount === 0
          ? this.$t('ticket-analysis-security-passed')
          : this.$t('ticket-analysis-security-result', { count: item.ruleCount });
      }
      if (item.activityTitle === 'DML_EXPLAIN' && item.dmlStatementCount != null) {
        return this.$t('ticket-analysis-dml-explain-result', {
          total: item.dmlStatementCount,
          skipped: (item.skippedBySizeLimit || 0) + (item.skippedByCountLimit || 0)
        });
      }
      return '--';
    },
    analysisEmptyText(item) {
      if (item.activityStatus === 'RUNNING') {
        return this.$t('ticket-analysis-running-detail');
      }
      return this.analysisResultText(item);
    },
    dmlExplainDetailText(item) {
      const failed = item.failedExplainCount || 0;
      const total = item.dmlStatementCount || 0;
      if (total === 0) {
        return this.$t('ticket-analysis-dml-explain-summary-empty', { total });
      }
      const sizeSkipped = item.skippedBySizeLimit || 0;
      const countSkipped = item.skippedByCountLimit || 0;
      const skipped = sizeSkipped + countSkipped;
      const estimates = (item.explainResults || []).map((result) => result.estimatedAffectedRows).filter((value) => value != null);
      let text;
      if (estimates.length) {
        const affectedRows = estimates.reduce((sum, value) => sum + value, 0);
        const summaryKey = skipped > 0 || failed > 0 ? 'ticket-analysis-dml-explain-summary-minimum' : 'ticket-analysis-dml-explain-summary';
        text = this.$t(summaryKey, { total, affectedRows });
      } else {
        text = this.$t('ticket-analysis-dml-explain-summary-without-estimate', { total });
      }
      if (skipped > 0) {
        const reasons = [];
        if (sizeSkipped > 0) {
          reasons.push(this.$t('ticket-analysis-dml-explain-summary-oversized', { count: sizeSkipped }));
        }
        if (countSkipped > 0) {
          reasons.push(this.$t('ticket-analysis-dml-explain-summary-over-count', { count: countSkipped }));
        }
        text += this.$t('ticket-analysis-dml-explain-summary-skipped', {
          skipped,
          reasons: reasons.join(this.$t('ticket-analysis-dml-explain-summary-reason-separator'))
        });
      }
      if (failed > 0) {
        text += this.$t('ticket-analysis-dml-explain-summary-failed', { failed });
      }
      return text;
    },
    dmlExplainStatementText(row) {
      if (!row.statementStartLines.length) {
        return this.$t('ticket-analysis-dml-explain-statement-summary-without-lines', {
          count: row.statementCount
        });
      }
      return this.$t('ticket-analysis-dml-explain-statement-summary', {
        count: row.statementCount,
        lines: row.statementStartLines.join(this.$t('ticket-analysis-dml-explain-line-separator'))
      });
    },
    dmlExplainDescription(row) {
      const status = row.status
        .split(' / ')
        .map((value) => this.$t(`ticket-analysis-dml-explain-status-${value}`))
        .join(' / ');
      if (!row.message) {
        return status;
      }
      return this.$t('ticket-analysis-dml-explain-description-with-reason', { status, reason: row.message });
    },
    dmlExplainRows(item) {
      const statements = new Map();
      [...(item.explainResults || [])]
        .sort((left, right) => left.index - right.index)
        .forEach((row) => {
          if (!statements.has(row.index)) {
            statements.set(row.index, []);
          }
          statements.get(row.index).push(row);
        });

      // A segment only combines adjacent SQL statements whose complete action and object sets match.
      const segments = [];
      for (const [index, details] of statements) {
        const signature = JSON.stringify(details.map(dmlExplainChangeKey).sort());
        const previous = segments[segments.length - 1];
        if (previous && index === previous.lastIndex + 1 && signature === previous.signature) {
          previous.lastIndex = index;
          previous.details.push(...details);
        } else {
          segments.push({
            signature,
            lastIndex: index,
            details: [...details]
          });
        }
      }
      return segments.flatMap((segment) => aggregateDmlExplainDetails(segment.details));
    },
    analysisElapsed(item) {
      if (!item.startTimeUtc) {
        return '--';
      }
      const end = item.finishTimeUtc || this.durationNow;
      return this.formatElapsed(end - item.startTimeUtc);
    },
    formatElapsed(milliseconds) {
      const totalSeconds = Math.max(0, Math.floor(milliseconds / 1000));
      const hours = Math.floor(totalSeconds / 3600);
      const minutes = Math.floor((totalSeconds % 3600) / 60);
      const seconds = totalSeconds % 60;
      return [hours, minutes, seconds].map((value) => String(value).padStart(2, '0')).join(':');
    },
    async loadTicketSqlContent(append = false) {
      if (this.ticketSqlLoadingMore) {
        return;
      }
      const lineCount = 1000;
      const startLine = append ? this.ticketSqlNextStartLine : 1;
      if (append && startLine > this.ticketSqlTotalLines) {
        return;
      }
      const { signal } = this.sqlRequests;
      this.ticketSqlLoadingMore = true;
      this.ticketSqlLoadFailed = false;
      try {
        const res = await this.$services.dmTicketPreviewApprovalSql({
          signal,
          data: { ticketId: this.ticketId, startLine, lineCount }
        });
        if (signal.aborted) return;
        if (!res.success) {
          this.ticketSqlLoadFailed = true;
          return;
        }
        const content = res.data?.content || '';
        this.ticketSqlTotalLines = res.data?.totalLines || 1;
        // Full-line previews may stop at the character budget well before lineCount.
        this.ticketSqlNextStartLine = startLine + content.split('\n').length;
        if (!append) {
          this.ticketSqlContent = content;
          this.ticketSqlContentInitialized = true;
          return;
        }
        this.ticketSqlContent += `\n${content}`;
      } finally {
        if (!signal.aborted) this.ticketSqlLoadingMore = false;
      }
    },
    async loadNextTicketSqlContent() {
      if (this.ticketSqlHasMore && !this.ticketSqlLoadFailed) {
        await this.loadTicketSqlContent(true);
      }
    },
    formatFileSize(size) {
      return formatExportFileSize(size);
    },
    stopTicketAutoRefresh() {
      this.ticketAutoRefreshActive = false;
      if (this.ticketAutoRefreshTimer) {
        window.clearTimeout(this.ticketAutoRefreshTimer);
        this.ticketAutoRefreshTimer = null;
      }
    },
    scheduleTicketAutoRefresh() {
      if (this.ticketAutoRefreshTimer) {
        window.clearTimeout(this.ticketAutoRefreshTimer);
        this.ticketAutoRefreshTimer = null;
      }

      const terminal = TICKET_TERMINAL_STATUSES.has(this.ticketDetail.ticketStatus);
      if (!this.ticketAutoRefreshActive) return;
      if (terminal && shouldRefreshRollback(this.rollbackBackup)) {
        const now = Date.now();
        if (!this.rollbackRefreshDeadline) this.rollbackRefreshDeadline = now + ROLLBACK_REFRESH_TIMEOUT_MS;
        if (now >= this.rollbackRefreshDeadline) {
          this.rollbackRefreshTimedOut = true;
          return;
        }
      } else {
        this.rollbackRefreshDeadline = null;
        this.rollbackRefreshTimedOut = false;
        const retryDetail = this.rollbackDetailFailures > 0 && this.rollbackDetailFailures <= ROLLBACK_DETAIL_MAX_RETRIES;
        if (terminal && !retryDetail) return;
      }

      let intervalMs = TICKET_AUTO_REFRESH_INTERVAL_MS;
      const jobStatus = this.autoExecJobInfo && this.autoExecJobInfo.status;
      if (this.autoExec && (jobStatus === 'EXECUTING' || jobStatus === 'PAUSING' || this.ticketDetail.ticketStatus === 'EXECUTING')) {
        intervalMs = TICKET_EXECUTING_REFRESH_INTERVAL_MS;
      }

      this.ticketAutoRefreshTimer = window.setTimeout(() => {
        this.refreshTicketAutomatically();
      }, intervalMs);
    },
    async refreshTicketAutomatically() {
      this.ticketAutoRefreshTimer = null;
      if (document.hidden || this.loading) {
        this.scheduleTicketAutoRefresh();
        return;
      }

      try {
        if (TICKET_TERMINAL_STATUSES.has(this.ticketDetail.ticketStatus)) {
          await this.queryRollbackBackupDetail();
        } else {
          await this.getTicketDetail('auto');
        }
      } finally {
        this.scheduleTicketAutoRefresh();
      }
    },
    handleShowEndAutoExecJobModal() {
      this.showEndAutoExecJobModal = true;
    },
    handleShowRetryAutoExecJobModal() {
      this.showRetryAutoExecJobModal = true;
    },
    handleShowSkipAutoExecTaskModal(task) {
      this.showSkipAutoExecTaskModal = true;
      this.selectedAutoExecTask = task;
    },
    handleShowContinueAutoExecTaskModal(task) {
      this.showContinueSkipAutoExecTaskModal = true;
      this.selectedAutoExecTask = task;
    },
    async handleEndAutoExecJob() {
      const res = await this.$services.dmTicketEndAutoExecJob({
        data: {
          ticketId: this.ticketId
        }
      });

      if (res.success) {
        this.$Message.success(this.$t('cao-zuo-cheng-gong'));
        await this.getTicketDetail();
        this.scheduleTicketAutoRefresh();
      }
    },
    async handleRetryAutoExecJob() {
      if (this.sqlRetryBlocked) {
        this.showRetryAutoExecJobModal = false;
        return;
      }
      const res = await this.$services.dmTicketRetryAutoExecJob({
        data: {
          ticketId: this.ticketId
        }
      });

      if (res.success) {
        this.$Message.success(this.$t('zhong-shi-cheng-gong'));
        await this.getTicketDetail();
        this.scheduleTicketAutoRefresh();
      }
      this.handleCloseModal();
    },
    async handleSkipAutoExecTask() {
      const res = await this.$services.dmTicketSkipAutoExecTask({
        data: {
          taskId: this.selectedAutoExecTask.taskId,
          ticketId: this.ticketId
        }
      });

      if (res.success) {
        this.$Message.success(this.$t('tiao-guo-cheng-gong'));
        await this.getTicketDetail();
        this.scheduleTicketAutoRefresh();
      }
      this.handleCloseModal();
    },
    async handleContinueAutoExecTask() {
      const res = await this.$services.dmTicketContinueAutoExecTask({
        data: {
          taskId: this.selectedAutoExecTask.taskId,
          ticketId: this.ticketId
        }
      });

      if (res.success) {
        this.$Message.success(this.$t('cao-zuo-cheng-gong'));
        await this.getTicketDetail();
        this.scheduleTicketAutoRefresh();
      }
    },
    handleTaskPageChange(page) {
      this.page = page;
      this.queryAutoExecTaskList();
    },
    async handleAutoExecSQL(task) {
      this.autoExecTaskSqlLoading = true;
      try {
        const res = await this.$services.dmTicketQueryAutoExecTaskSql({
          data: {
            ticketId: this.ticketId,
            taskId: task.taskId
          }
        });
        if (res.success) {
          this.selectedAutoExecTask = task;
          this.selectedAutoExecTaskSql = res.data || '';
          this.showAutoExecTaskSQLModal = true;
        }
      } finally {
        this.autoExecTaskSqlLoading = false;
      }
    },
    async handleSwitchAutoExecSQL(direction) {
      let targetIndex = this.selectedAutoExecTaskIndex + direction;
      if (targetIndex < 0 || targetIndex >= this.autoExecTaskList.length) {
        const loaded = await this.queryAutoExecTaskList(this.page + direction);
        if (!loaded) {
          return;
        }
        targetIndex = direction < 0 ? this.autoExecTaskList.length - 1 : 0;
      }
      const targetTask = this.autoExecTaskList[targetIndex];
      if (targetTask) {
        await this.handleAutoExecSQL(targetTask);
      }
    },
    handleRefreshTaskList() {
      this.loadAutoExecExecutionData({ modal: true });
      this.queryRollbackBackupDetail();
    },
    async handleAutoExecLog(task = null) {
      const res = await this.$services.dmTicketAutoExecLog({
        data: {
          taskId: task ? task.taskId : null,
          jobId: this.autoExecJobInfo.id,
          dependBizType: task ? 'AUTO_EXEC_TASK' : 'AUTO_EXEC_JOB'
        }
      });

      if (res.success) {
        if (!task) {
          this.autoExecJobLogList = res.data;
          this.showAutoExecJobLogModal = true;
        } else {
          this.autoExecTaskLogList = res.data;
          this.showAutoExecTaskLogModal = true;
        }
      }
    },
    async loadAutoExecExecutionData({ isExport = this.isExportTicket, targetPage = this.page, modal = false } = {}) {
      const seq = ++this.autoExecLoadSeq;
      const requests = [
        this.$services.dmTicketQueryAutoExecJobInfo({ data: { ticketId: this.ticketId }, modal }),
        this.$services.dmTicketQueryAutoExecTaskList({
          data: {
            ticketId: this.ticketId,
            page: {
              pageNum: targetPage,
              pageSize: this.pageSize
            }
          },
          modal
        }),
        // Keep progress polling non-blocking if Worker or progress lookup transiently fails.
        this.isOnlineDdlJob ? null : this.$services.dmTicketQueryAutoExecProgress({ data: { ticketId: this.ticketId }, modal: false })
      ];
      if (isExport) {
        requests.push(this.$services.dmTicketQueryAutoExecExportFiles({ data: { ticketId: this.ticketId }, modal: false }));
      }

      const [jobRes, taskRes, progressRes, filesRes] = await Promise.all(requests);
      if (seq !== this.autoExecLoadSeq) {
        return false;
      }

      if (jobRes && jobRes.success && jobRes.data) {
        this.autoExecJobInfo = jobRes.data;
        if (jobRes.data.enableTransactional) {
          this.autoExecTaskColumns = this.autoExecTaskColumnsWithTrans;
        } else {
          this.autoExecTaskColumns = this.autoExecTaskColumnsWithoutTrans;
        }
      }

      let taskLoaded = false;
      if (taskRes && taskRes.success && taskRes.data) {
        this.autoExecTaskList = taskRes.data.records;
        this.page = taskRes.data.current;
        this.pageSize = taskRes.data.size;
        this.total = taskRes.data.total;
        taskLoaded = true;
      }

      if (progressRes && progressRes.success) {
        this.autoExecProgress = progressRes.data || null;
      }

      if (isExport) {
        if (filesRes && filesRes.success && filesRes.data) {
          this.autoExecExportCanDownload = Boolean(filesRes.data.canDownload);
          if (Array.isArray(filesRes.data.files)) {
            this.autoExecExportFiles = filesRes.data.files;
          } else {
            this.autoExecExportFiles = [];
          }
          this.autoExecExportFilesLoaded = true;
        }
      } else {
        this.autoExecExportCanDownload = false;
        this.autoExecExportFiles = [];
        this.autoExecExportFilesLoaded = false;
      }

      return taskLoaded;
    },
    async queryAutoExecTaskList(targetPage = this.page) {
      const res = await this.$services.dmTicketQueryAutoExecTaskList({
        data: {
          ticketId: this.ticketId,
          page: {
            pageNum: targetPage,
            pageSize: this.pageSize
          }
        }
      });

      if (res.success) {
        this.autoExecTaskList = res.data.records;
        this.page = res.data.current;
        this.pageSize = res.data.size;
        this.total = res.data.total;
        return true;
      }
      return false;
    },
    handleShowManualExecuteModal(type) {
      this.confirmInfo = {
        ticketId: this.ticketId,
        confirmActionType: type,
        confirmUid: this.userInfo.uid,
        conformerUid: this.userInfo.uid,
        comment: '',
        ddlSqlExecType: 'DIRECT',
        noneDdlSqlExecType: 'DIRECT'
      };
      this.showManualExecuteModal = true;
    },
    resetExecutionConfig() {
      this.confirmInfo = {
        ticketId: this.ticketId,
        confirmActionType: 'CONFIRM',
        comment: '',
        ddlSqlExecType: 'DIRECT',
        noneDdlSqlExecType: 'DIRECT',
        autoExecConfig: {
          enableTransactional: false,
          enableRollbackBackup: false,
          errorStrategy: 'NONE',
          retryWaitTime: 111, // Unit seconds
          retryCount: 2, // Number of retries
          autoExecType: 'IMMEDIATE', // [IMMEDITE, SPECIFY TIME]
          execTime: dayjs(), // Scheduled implementation time
          ddlExecType: 'DIRECT'
        }
      };
    },
    handleRollbackBackupToggle(enabled) {
      this.confirmInfo.autoExecConfig.enableRollbackBackup = enabled;
      if (enabled) {
        this.confirmInfo.autoExecConfig.enableTransactional = true;
      }
    },
    async queryRollbackBackupDetail() {
      const ticketId = this.ticketId;
      if (!ticketId) {
        return;
      }
      const requestId = ++this.rollbackRequestId;
      const res = await this.$services.dmTicketRollbackDetail({ data: { ticketId } }).catch(() => null);
      if (ticketId !== this.ticketId || requestId !== this.rollbackRequestId) {
        return;
      }
      if (res?.success) {
        this.rollbackDetailFailures = 0;
        this.rollbackBackup = res.data?.pluginAvailable ? res.data : {};
      } else {
        this.rollbackDetailFailures++;
      }
      if (this.sqlRetryBlocked) {
        this.showRetryAutoExecJobModal = false;
      }
    },
    handleShowTicketContentModal() {
      this.showTicketContentModal = true;
    },
    async loadFullTicketSql() {
      const chunks = [];
      let startLine = 1;
      let totalLines = Math.max(1, this.ticketSqlTotalLines);
      while (startLine <= totalLines) {
        const res = await this.$services.dmTicketPreviewApprovalSql({
          data: {
            ticketId: this.ticketId,
            startLine,
            lineCount: 1000
          }
        });
        if (!res.success) {
          return '';
        }
        chunks.push(res.data?.content || '');
        totalLines = Math.max(1, res.data?.totalLines || totalLines);
        startLine += 1000;
      }
      return chunks.join('\n');
    },
    async loadTicketSqlBlob(signal) {
      if (!this.isImportTicket) {
        const content = await this.loadFullTicketSql();
        return content ? new Blob([content], { type: 'text/plain;charset=utf-8' }) : null;
      }
      const headers = { Accept: 'application/octet-stream, application/json' };
      const data = { ticketId: this.ticketId };
      const response = await this.$services.dmTicketDownloadApprovalSql({ data, signal, headers, responseType: 'blob', noStatus: true });
      if (signal.aborted || response instanceof Error || (response.status && response.status !== 200)) return null;
      const blob = response.data instanceof Blob ? response.data : response;
      if (
        blob instanceof Blob &&
        blob.type.includes('application/octet-stream') &&
        blob.size &&
        blob.size === Number(this.ticketDetail.attachmentFileSize)
      ) {
        return blob;
      }
      let message;
      if (blob instanceof Blob && blob.type.includes('application/json')) {
        const error = await blob
          .text()
          .then(JSON.parse)
          .catch(() => null);
        message = formatError(error?.msg || error?.message || '');
      }
      if (!signal.aborted) errorQueue.addError({ content: message || this.$t('imp-detail-load-failed') });
      return null;
    },
    async handleCopyTicketSql() {
      if (this.sqlContentAction || this.missingImportSql) return;
      const { signal } = this.sqlRequests;
      this.sqlContentAction = 'copy';
      try {
        const file = this.isImportTicket ? await this.loadTicketSqlBlob(signal) : null;
        const content = this.isImportTicket ? await file?.text() : await this.loadFullTicketSql();
        if (content && !signal.aborted) await this.copyText(content);
      } finally {
        if (!signal.aborted) this.sqlContentAction = '';
      }
    },
    async handleDownloadTicketSql() {
      if (this.sqlContentAction || this.missingImportSql) return;
      const { signal } = this.sqlRequests;
      this.sqlContentAction = 'download';
      try {
        const blob = await this.loadTicketSqlBlob(signal);
        if (!blob || signal.aborted) return;
        const link = document.createElement('a');
        link.href = URL.createObjectURL(blob);
        link.download = this.ticketDetail.attachmentFileName || `ticket-${this.ticketDetail.id || this.ticketId}.sql`;
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 1000);
      } finally {
        if (!signal.aborted) this.sqlContentAction = '';
      }
    },
    handleCopyTicketUrl() {
      this.copyText(window.location.href);
    },
    handleShowCloseTicketModal() {
      this.showCloseTicketModal = true;
    },
    async getTicketDetail(type) {
      if (this.loading) {
        return;
      }
      const showLoading = type !== 'auto';
      if (showLoading) {
        this.loading = true;
      }
      const data = {
        ticketId: this.ticketId,
        refreshCache: type === 'refresh'
      };
      try {
        const res = await this.$services.rdpTicketQueryTicketBaseInfo({ data, modal: showLoading });
        if (!this.ticketAutoRefreshActive) return;

        if (res.success) {
          this.ticketType = res.data?.approBiz;
          const ticketDetail = res.data;
          ticketDetail.ticketProcessVOList.forEach((item) => {
            item.execUserName = '';
            item.execMsg = '';
            const systemHandler = this.$t('clouddm-system-handler');
            if (item.stageContext) {
              const stageContext = JSON.parse(item.stageContext);
              item.execUserName = stageContext.execUserName ? stageContext.execUserName.join(', ') : '';
              item.execUserNameList = stageContext.execUserName;
              item.execMsg = stageContext.execMsg;
              // Analysis is always done by the system. An execution step is attributed to the system only when it
              // was executed by the system; a manually completed step keeps its real operator.
              // Auto-execution after approval is already recorded as CloudDM with the product icon, so it stays unchanged.
              const systemExecuted = item.ticketStage === 'EXPLAIN' || (item.ticketStage === 'EXECUTION' && stageContext.autoExecute);
              if (systemExecuted && item.execUserName !== 'CloudDM') {
                item.execUserName = systemHandler;
                item.execUserNameList = [systemHandler];
              }
            }
            if (!item.execUserName && ['EXPLAIN', 'EXECUTION'].includes(item.ticketStage)) {
              item.execUserName = systemHandler;
              item.execUserNameList = [systemHandler];
            }
          });
          switch (res.data?.approBiz) {
            case 'DATA_SOURCE_AUTH':
              const resAuth = await this.$services.rdpTicketQueryDataSourceAuthTicketDetail({ data: { ticketId: this.ticketId } });
              if (!resAuth.success) {
                return;
              }
              ticketDetail.applyAuths = resAuth.data.applyAuths;
              this.authList = resAuth.data.applyAuths;
              break;
            case 'DM_QUERY':
            case 'DM_CHANGE':
              const resQuery = await this.$services.dmTicketQueryQueryTicketDetail({
                data: {
                  ticketId: this.ticketId
                }
              });
              if (!resQuery.success || !this.ticketAutoRefreshActive) {
                return;
              }
              this.noPassedRuleList = resQuery.data.checkedList || [];
              this.analysisBehaviors = resQuery.data.behaviors || [];
              this.analysisSqlCount = resQuery.data.totalCount ?? null;
              this.autoExec = resQuery.data.autoExec;
              ticketDetail.importFormat = resQuery.data.importFormat;
              ticketDetail.purpose = resQuery.data.purpose;
              ticketDetail.exportFormat = resQuery.data.exportFormat;
              if (resQuery.data?.autoExec) {
                const isExport = res.data?.approBiz === 'DM_QUERY' && resQuery.data.purpose === 'EXPORT';
                await this.loadAutoExecExecutionData({ isExport, modal: showLoading });
              } else {
                this.autoExecProgress = null;
                this.autoExecExportCanDownload = false;
                this.autoExecExportFiles = [];
                this.autoExecExportFilesLoaded = false;
              }
              this.rollbackDetailFailures = 0;
              await this.queryRollbackBackupDetail();
              ticketDetail.ticketMessage = resQuery.data?.ticketMessage || '';
              ticketDetail.contentType = resQuery.data?.contentType || 'INLINE';
              ticketDetail.attachmentId = resQuery.data?.attachmentId;
              ticketDetail.attachmentFileName = resQuery.data?.attachmentFileName || '';
              ticketDetail.attachmentFileSize = resQuery.data?.attachmentFileSize || 0;
              break;
            default:
              break;
          }
          if (!this.ticketAutoRefreshActive) return;
          if (this.ticketDetail.attachmentId !== ticketDetail.attachmentId) {
            this.sqlRequests.abort();
            this.sqlRequests = new AbortController();
            this.sqlContentAction = '';
            this.showTicketContentModal = false;
            this.ticketSqlContent = '';
            this.ticketSqlLoadFailed = false;
            this.ticketSqlContentInitialized = false;
            this.ticketSqlLoadingMore = false;
          }
          this.ticketDetail = ticketDetail;
          if (this.rollbackDetailFailures && !this.ticketAutoRefreshTimer) {
            this.scheduleTicketAutoRefresh();
          }
          const validStepKeys = new Set(this.ticketProgressSteps.map((step) => step.key));
          if (!this.ticketStepManuallySelected || !validStepKeys.has(this.selectedStepKey)) {
            const currentStep = this.ticketProgressSteps.find((step) => ['active', 'failed'].includes(step.state));
            const defaultStep = currentStep || this.ticketProgressSteps[this.ticketProgressSteps.length - 1];
            this.selectedStepKey = defaultStep?.key || 'CREATE';
            this.ticketStepManuallySelected = false;
          }

          if (this.showTicketSql && !this.missingImportSql && !this.ticketSqlContentInitialized && (!this.ticketSqlLoadFailed || showLoading)) {
            await this.loadTicketSqlContent();
          }
        }
      } finally {
        if (showLoading) {
          this.loading = false;
        }
      }
    },
    async cancelTicket() {
      const data = {
        ticketId: this.ticketId,
        approvalType: this.ticketDetail.approType,
        approIdentity: this.ticketDetail.approIdentity
      };
      const res = await this.$services.dmTicketCancel({ data });
      if (res.success) {
        this.$Message.success(this.$t('che-xiao-cheng-gong'));
        this.showCancelTicketModal = false;
        await this.getTicketDetail();
      }
    },
    async handleConfirmTicket() {
      if (this.confirmSubmitting || !this.canConfirmExecution) {
        return;
      }
      if (this.$route.params.id !== this.ticketId || String(this.ticketDetail.id) !== this.ticketId || this.confirmInfo.ticketId !== this.ticketId) {
        return;
      }
      this.confirmSubmitting = true;
      appLogger.debug(this.confirmInfo.confirmActionType);
      try {
        if (!this.confirmInfo.requestId) this.confirmInfo.requestId = `confirm_${Date.now()}_${Math.random().toString(36).slice(2)}`;
        const data = { ...this.confirmInfo, autoExecConfig: { ...this.confirmInfo.autoExecConfig } };
        if (data.autoExecConfig.autoExecType === 'MANUAL_EXEC') {
          data.confirmActionType = 'CONFIRM';
          data.autoExecConfig.execTime = null;
          data.autoExecConfig.ddlExecType = 'DIRECT';
          data.autoExecConfig.enableRollbackBackup = false;
        } else if (data.confirmActionType === 'CONFIRM') {
          data.autoExecConfig.execTime = data.autoExecConfig.execTime?.valueOf() ?? null;
          if (!this.useOnlineDdl && data.autoExecConfig.ddlExecType === 'ONLINE_DDL') {
            data.autoExecConfig.ddlExecType = 'DIRECT';
          }
        }
        const res = await this.$services.dmTicketConfirm({ data });
        if (res.success && this.ticketAutoRefreshActive) {
          this.$Message.success(this.$t('cao-zuo-cheng-gong'));
          this.handleCloseModal();
          await this.getTicketDetail();
          this.scheduleTicketAutoRefresh();
        }
      } finally {
        this.confirmSubmitting = false;
      }
    },

    canApproveTask(step, task) {
      if (!this.ticketDetail.canApproval || step.state !== 'active') {
        return false;
      }

      if (step.approvalActivity) {
        return task.status === APPROVAL_TASK_STATUSES.PENDING && task.approverUid === this.userInfo.uid;
      }
      return task.approverName === this.userInfo.username;
    },
    handleShowApprovalModal(processActivityId) {
      this.approvalData.processActivityId = processActivityId;
      this.showApprovalModal = true;
    },
    async handleApproval() {
      const { rejected, comment } = this.approvalData;
      const res = await this.$services.rdpTicketApproval({
        data: {
          ticketId: this.ticketId,
          comment,
          processActivityId: this.approvalData.processActivityId,
          rejected: rejected === 'true'
        }
      });

      if (res.success) {
        this.$Message.success(this.$t('shen-pi-cheng-gong'));
        this.handleCloseModal();
        await this.getTicketDetail();
      }
    },
    handleCloseModal() {
      this.approvalData = {
        rejected: 'false',
        comment: ''
      };
      this.showApprovalModal = false;
      this.showCancelTicketModal = false;
      this.showTicketContentModal = false;
      this.showAiDetailModal = false;
      this.activeAiSqlGroup = null;
      this.showAiSqlModal = false;
      this.activeAiSqlText = '';
      this.showManualExecuteModal = false;
      this.showCloseTicketModal = false;
      this.showAutoExecJobLogModal = false;
      this.showAutoExecTaskLogModal = false;
      this.showAutoExecTaskSQLModal = false;
      this.selectedAutoExecTaskSql = '';
      this.showRetryAutoExecJobModal = false;
      this.showEndAutoExecJobModal = false;
      this.showSkipAutoExecTaskModal = false;
      this.showContinueSkipAutoExecTaskModal = false;
    },
    async closeTicket() {
      const data = {
        ticketId: this.ticketId
      };
      const res = await this.$services.rdpTicketClose({ data });
      if (res.success) {
        this.$Message.success(this.$t('guan-bi-cheng-gong'));
        await this.getTicketDetail();
      }
      this.handleCloseModal();
    },
    handleGoToTheApproval() {
      window.open(this.ticketDetail.pcUrl);
    },
    checkRoleResultList() {
      if (!this.showCheckedOnlyError) {
        return this.analysisRuleResults;
      } else {
        return this.analysisRuleResults.filter((rule) => rule.ruleLevel !== 'SUGGEST');
      }
    }
  }
};
</script>

<style lang="less" scoped>
.ticket-approval-table {
  min-width: 0;
}
.ticket-approval-comment {
  display: block;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.ticket-approval-progress {
  padding: 0;
  list-style: none;
}
.ticket-approval-row__rule {
  grid-column: ~'5 / -1';
  min-width: 0;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
  text-align: right;
}
@media (max-width: 1079px) {
  .ticket-approval-row__rule {
    grid-column: ~'3 / -1';
    text-align: left;
  }
}
.ticket-processors {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  line-height: 24px;
}

.ticket-processors__summary {
  min-width: 0;
  overflow: hidden;
  color: var(--text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ticket-processors__more {
  display: none;
  flex: none;
  padding: 0;
  border: 0;
  background: transparent;
  color: #1b61c9;
  font: inherit;
  white-space: nowrap;
  cursor: pointer;
}

.ticket-processors--overflow .ticket-processors__more {
  display: block;
}

.ticket-processors__list {
  display: flex;
  flex-wrap: wrap;
  align-content: flex-start;
  gap: 8px;
  min-height: 96px;
  max-height: ~'min(360px, 50vh)';
  margin: 0;
  padding: 16px 0;
  overflow-y: auto;
  list-style: none;
}

.ticket-processors__person {
  min-width: 0;
  max-width: ~'min(280px, 100%)';
  padding: 4px 12px;
  overflow: hidden;
  border-radius: 6px;
  background: var(--bg-tertiary);
  color: var(--text-primary);
  font-size: 14px;
  line-height: 24px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.horizontal-align {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ticket-detail-container {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 0;
  box-sizing: border-box;
  padding: 20px;
  overflow-x: hidden;
  overflow-y: auto;

  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .ticket-detail-status {
    margin-top: 16px;

    :deep(.ant-card-body) {
      padding: 12px !important;
    }
  }

  .ticket-title-p {
    line-height: 20px;
    margin-bottom: 12px;
  }

  .ivu-card-head p,
  .ivu-card-head-inner {
    overflow: visible;
  }

  .ticket-title {
    font-size: 14px;
    font-family: PingFangSC-Semibold;
    font-weight: 500;
  }

  .ticket-status-total {
    display: flex;
    align-items: center;
    border: 1px solid #f8d090;
    background: #fff8ec;
    border-radius: 10px;
    color: #ffa30e;
    font-size: 12px;
    padding: 2px 8px;
    margin-left: 8px;
    margin-right: 5px;
  }

  .ticket-detail-summary {
    font-size: 12px;
    font-family: PingFangSC-Regular;
    font-weight: 400;
    padding-right: 200px;

    &.with-analysis-summary {
      padding-right: 500px;
    }

    .ticket-detail-item {
      margin-top: 6px;
      margin-right: 80px;
      color: @font-color;
      display: inline-block;

      .ticket-detail-item-title {
        color: @icon-color;
      }
    }
  }

  .ticket-analysis-summary {
    position: absolute;
    top: 18px;
    right: 132px;
    width: 300px;
    padding-left: 24px;
    border-left: 1px solid #e8eaec;
    font-size: 12px;

    > div {
      display: grid;
      grid-template-columns: 76px 1fr;
      gap: 8px;
      margin-bottom: 10px;
    }

    span {
      color: @icon-color;
    }

    strong {
      font-weight: 500;
    }
  }

  .ticket-status-total.analysis-status {
    color: var(--ticket-running-color, #1677ff);
    border-color: var(--ticket-running-border, #91caff);
    background: var(--ticket-running-bg, #e6f4ff);
  }

  .ticket-detail-operators {
    position: absolute;
    right: 14px;
    top: 10px;
    display: flex;

    button {
      margin-left: 10px;
    }
  }

  .ticket-content {
    margin-top: 20px;

    :deep(.ivu-card-body) {
      padding: 0 0;
    }

    :deep(.ivu-table-wrapper-with-border) {
      border: 0;
    }

    .analysis-result-empty,
    .analysis-result-overview {
      padding: 24px;
      color: @icon-color;
      text-align: center;
    }

    .analysis-result-overview {
      color: @text-color;
      font-size: 14px;
    }

    .analysis-result-tabs {
      :deep(.ivu-tabs-bar) {
        margin-bottom: 0;
      }

      :deep(.ivu-tabs-tabpane) {
        min-height: 72px;
      }
    }

    .analysis-rule-toolbar {
      display: flex;
      justify-content: flex-end;
      padding: 12px 16px 0;
    }

    .collapsible-card-title {
      display: flex;
      align-items: center;
      justify-content: space-between;
      width: 100%;
    }

    .ticket-content-title {
      display: flex;
      align-items: center;
      justify-content: space-between;
      min-width: 0;
    }

    .ticket-content-title-main,
    .ticket-attachment-meta {
      display: flex;
      align-items: center;
    }

    .ticket-attachment-meta {
      gap: 8px;
      margin-left: 16px;
      color: @icon-color;
      font-size: 12px;
      font-weight: 400;
    }
  }

  .compact-ticket-content {
    :deep(.ivu-card-body) {
      padding: 0;
    }

    .ticket-content-entry {
      display: flex;
      align-items: center;
      justify-content: space-between;
      min-height: 52px;
      padding: 0 20px;
      cursor: pointer;

      &:hover {
        background: #f8f8f9;
      }

      &:focus-visible {
        outline: 2px solid #57a3f3;
        outline-offset: -2px;
      }
    }

    .ticket-content-title-main {
      min-width: 0;

      .parse-error-msgContent {
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
      }
    }

    .ticket-content-entry-meta {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      gap: 8px;
      margin-left: 16px;
      color: @icon-color;
      font-size: 12px;
    }
  }

  .ticket-detail-wrapper {
    position: relative;
    color: @font-color;

    .step-item {
      padding: 7px;
      display: flex;
      align-items: center;
      width: 100%;

      &.current-step {
        box-shadow: rgba(0, 0, 0, 0.16) 0px 1px 4px;
        border-radius: 5px;
        cursor: pointer;
      }

      &.analysis-step {
        flex-direction: column;
        align-items: stretch;

        &.current-step {
          box-shadow: none;
          border: 1px solid #d6e4ff;
          background: #f7faff;
        }
      }

      .step-item-item {
        position: relative;
        width: 100%;
        display: flex;
        align-items: center;
        flex: 1;

        .step-detail-label {
          min-width: 40px;
        }

        .step-detail-value,
        .content {
          display: inline-block;
          vertical-align: middle;
        }

        .line {
          //height: 20px;
          width: 2px;
          background: red;
          position: absolute;
          left: 9px;
          bottom: 22px;
        }

        .status {
          display: flex;
          align-items: center;
          border-radius: 12px;
          padding-right: 4px;
          font-weight: bold;
          margin-right: 5px;
        }
      }

      &:last-child {
        margin-bottom: 0;
      }
    }

    .analysis-toggle {
      margin-left: auto;
      padding: 0 4px;
      color: @font-color;
    }

    .analysis-detail-list {
      width: 75%;
      margin: 4px 0 0 25%;
    }

    .analysis-detail-row {
      display: grid;
      grid-template-columns: 22% 16% 1fr 100px;
      align-items: center;
      min-height: 42px;
      border-top: 1px solid #e8eaec;

      > div {
        padding: 8px 12px;
      }
    }

    .analysis-detail-header {
      min-height: 36px;
      color: @icon-color;
      font-weight: 500;
    }

    .analysis-item-status {
      display: inline-block;
      padding: 2px 8px;
      border-radius: 3px;
      font-size: 12px;

      &.status-finished {
        color: #389e0d;
        background: #f6ffed;
      }

      &.status-running {
        color: var(--ticket-running-color, #1677ff);
        background: var(--ticket-running-bg, #e6f4ff);
      }

      &.status-failed {
        color: #cf1322;
        background: #fff1f0;
      }

      &.status-init {
        color: #8c8c8c;
        background: #f5f5f5;
      }
    }

    .analysis-result {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }

  .ticket-status {
    display: flex;
    align-items: center;
    margin-left: 5px;

    .content {
      padding: 2px 5px;
      border-radius: 2px;
      color: #fff;
      font-weight: bold;
    }
  }
}

.responsive-sql-modal-editor {
  position: relative;
  height: clamp(320px, 62vh, 720px);
  overflow: hidden;

  :deep(.read-only-editor-wrapper),
  :deep(.read-only-editor) {
    height: 100% !important;
  }
}

.ticket-approval-form :deep(.ivu-form-item) {
  margin-bottom: 16px;
}

.ticket-approval-form :deep(.ivu-form-item:last-child) {
  margin-bottom: 0;
}

.ticket-execute-config__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 16px;
  margin-top: 16px;
}

.ticket-execute-form {
  padding: 8px 0;

  :deep(.ivu-form-item) {
    margin-bottom: 16px;
  }

  :deep(.ivu-form-item:last-child) {
    margin-bottom: 0;
  }
}

.ticket-execute-mode-options {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;

  :deep(.ivu-radio-wrapper) {
    margin-right: 0;
    color: var(--text-primary);
  }
}

.ticket-execute-schedule {
  width: 100%;
  max-width: 320px;
}

.ticket-ddl-tip {
  margin: -8px 0 16px;
  color: var(--text-tertiary);
  font-size: 12px;
  line-height: 20px;
}

.ticket-transaction-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ellipsis {
  max-width: 200px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
}

.parse-error-msgContent {
  margin-left: 20px;
  color: red;
}

.validation-content {
  padding: 16px;

  .rule-item {
    background: white;
    border: 1px solid #f0f0f0;
    border-radius: 6px;
    padding: 12px;
    padding-bottom: 6px;
    margin-bottom: 8px;
    box-shadow: 0 1px 3px rgba(0, 0, 0, 0.1);

    &:last-child {
      margin-bottom: 0;
    }

    .rule-header {
      display: flex;
      align-items: center;
      margin-bottom: 5px;

      .rule-level {
        margin-right: 8px;
        font-weight: 500;
      }

      .rule-name {
        font-weight: 600;
        color: #262626;
      }

      .rule-lines {
        display: flex;
        align-items: center;
        font-size: 12px;
        padding-left: 10px;

        .lines-label {
          color: #8c8c8c;
          margin-right: 4px;
        }

        .lines-content {
          color: #595959;
          background: #f5f5f5;
          padding: 2px 6px;
          margin-right: 5px;
          border-radius: 3px;
          font-family: monospace;
        }
      }
    }

    .rule-desc {
      color: #595959;
      line-height: 1.5;
      margin-bottom: 5px;
    }
  }
}

.ticket-detail-page {
  width: 100%;
  height: 100%;
  min-height: 0;
  color: var(--text-primary);
  background: var(--bg-card);
  overflow: hidden;
}

:global([data-theme='dark'] .ticket-detail-page) {
  --ticket-running-color: var(--link-color);
  --ticket-running-bg: color-mix(in srgb, var(--link-color) 12%, var(--bg-card));
  --ticket-running-border: color-mix(in srgb, var(--link-color) 30%, var(--border-primary));
}

.ticket-detail-page .ticket-detail-container {
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: 14px;
  width: 100%;
  height: 100%;
  min-height: 0;
  padding: 16px 24px 24px;
  overflow-x: hidden;
  overflow-y: auto;
  scrollbar-gutter: stable;
}

.ticket-detail-page .page-section {
  flex: none;
  margin: 0;
}

.ticket-info-section,
.ticket-progress-card,
.ticket-auth-section {
  padding: 20px 24px;
  border: 1px solid var(--border-primary);
  border-radius: 8px;
  background: var(--bg-card);
  box-shadow: 0 2px 8px rgba(31, 41, 55, 0.05);
}

.ticket-info-section,
.ticket-progress-card {
  padding-top: 16px;
  padding-bottom: 16px;
}

.ticket-progress-card {
  container-type: inline-size;
}

.ticket-auth-list {
  margin-top: 18px;
  border-top: 1px solid var(--border-light);
  border-bottom: 1px solid var(--border-light);
}

.ticket-auth-record {
  padding: 18px 0;
}

.ticket-auth-record + .ticket-auth-record {
  border-top: 1px solid var(--border-light);
}

.ticket-auth-record__meta {
  display: grid;
  grid-template-columns: minmax(180px, 0.8fr) minmax(180px, 1fr) minmax(240px, 1.2fr);
  gap: 24px;
}

.ticket-auth-record__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.ticket-auth-record__field > span,
.ticket-auth-record__permissions-title {
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 18px;
}

.ticket-auth-record__field > strong {
  overflow-wrap: anywhere;
  color: var(--text-primary);
  font-size: 14px;
  font-weight: 500;
  line-height: 22px;
}

.ticket-auth-record__datasource {
  display: flex;
  gap: 8px;
  align-items: center;
}

.ticket-auth-record__datasource-info {
  display: flex;
  min-width: 0;
  flex-direction: column;
}

.ticket-auth-record__datasource-name,
.ticket-auth-record__datasource-id {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ticket-auth-record__datasource-name {
  color: var(--text-primary);
  font-size: 14px;
  font-weight: 500;
  line-height: 20px;
}

.ticket-auth-record__datasource-id {
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 400;
  line-height: 18px;
}

.ticket-auth-record__permissions {
  display: grid;
  grid-template-columns: 112px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px dashed var(--border-light);
}

.ticket-auth-record__permissions-title {
  padding-top: 3px;
}

.ticket-auth-labels {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ticket-auth-label {
  display: inline-flex;
  align-items: center;
  min-height: 28px;
  padding: 3px 10px;
  border: 1px solid var(--border-light);
  border-radius: 6px;
  color: var(--text-primary);
  background: var(--bg-secondary);
  font-size: 13px;
  line-height: 20px;
}

.ticket-auth-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 132px;
  margin-top: 18px;
  border-radius: 8px;
  color: var(--text-secondary);
  background: var(--bg-secondary);
}

.ticket-auth-empty__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: 8px;
  color: var(--primary-color);
  background: color-mix(in srgb, var(--primary-color) 10%, var(--bg-card));
  font-size: 20px;
}

.ticket-overview {
  margin-top: 12px;
}

.ticket-overview__purpose {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 12px;
  margin-bottom: 12px;
  color: var(--text-primary);
  font-size: 14px;
}

.ticket-info-section__header,
.ticket-info-section__heading,
.ticket-overview__actions,
.ticket-meta-item__value,
.ticket-meta-item__label--with-icon,
.ticket-state-badge,
.ticket-progress,
.ticket-progress-step,
.ticket-progress-step__content,
.analysis-summary-row__elapsed,
.ticket-sql-toolbar,
.ticket-sql-toolbar__meta,
.ticket-sql-toolbar__actions,
.ticket-sql-file {
  display: flex;
  align-items: center;
}

.ticket-info-section__header,
.ticket-sql-toolbar {
  justify-content: space-between;
}

.ticket-info-section__header {
  align-items: center;
  gap: 24px;
}

.ticket-info-section__heading {
  flex: 1;
  gap: 24px;
  min-width: 0;
}

.ticket-info-section__label {
  flex: none;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 500;
  line-height: 28px;
  white-space: nowrap;
}

.ticket-info-section__title {
  flex: 1;
  min-width: 0;
  color: var(--text-primary);
  font-size: 18px;
  font-weight: 600;
  line-height: 28px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ticket-overview__actions {
  flex: none;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}

.ticket-overview__actions :deep(.ivu-btn) {
  margin: 0;
}

.ticket-refresh-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  vertical-align: middle;
}

.ticket-state-badge,
.analysis-item-status {
  width: fit-content;
  min-height: 24px;
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
  line-height: 20px;
  white-space: nowrap;
}

.ticket-state-badge {
  gap: 5px;
}

.ticket-state-badge--success,
.analysis-item-status.status-finished {
  color: var(--success-color);
  background: color-mix(in srgb, var(--success-color) 10%, var(--bg-card));
}

.ticket-state-badge--running,
.analysis-item-status.status-running,
.analysis-item-status.status-active {
  color: var(--ticket-running-color, #1677ff);
  background: var(--ticket-running-bg, #e6f4ff);
}

.ticket-state-badge--error,
.analysis-item-status.status-failed {
  color: var(--error-color);
  background: color-mix(in srgb, var(--error-color) 8%, var(--bg-card));
}

.ticket-state-badge--neutral,
.analysis-item-status.status-init,
.analysis-item-status.status-pending,
.analysis-item-status.status-canceled {
  color: var(--text-secondary);
  background: var(--bg-tertiary);
}

.ticket-overview__primary-grid,
.ticket-overview__secondary-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0;
  padding: 14px 0;
  border-top: 1px solid var(--border-light);
}

.ticket-overview__primary-grid--with-target-database {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}

.ticket-overview__secondary-grid--with-target-database {
  grid-template-columns: minmax(180px, 1fr) minmax(180px, 1fr) minmax(320px, 2fr);
}

.ticket-overview__secondary-grid--with-target-database.ticket-overview__secondary-grid--with-backup {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}

.ticket-meta-item__link {
  color: var(--primary-color);
  font-size: 14px;
  line-height: 20px;
}

.ticket-overview__secondary-grid {
  padding-bottom: 0;
}

.ticket-meta-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
  padding: 0 20px;
  border-left: 1px solid var(--border-light);
  color: var(--text-primary);
  font-size: 14px;
}

.ticket-overview__primary-grid .ticket-meta-item:first-child,
.ticket-overview__secondary-grid .ticket-meta-item:first-child {
  padding-left: 0;
  border-left: 0;
}

.ticket-overview__primary-grid .ticket-meta-item:last-child,
.ticket-overview__secondary-grid .ticket-meta-item:last-child {
  padding-right: 0;
}

.ticket-meta-item__label,
.ticket-step-summary__item > span,
.ticket-activity-row > div > span,
.analysis-summary-row__elapsed > span {
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 400;
}

.ticket-meta-item__label--with-icon {
  gap: 7px;
}

.ticket-meta-item__label--with-icon :deep(.ivu-icon) {
  color: var(--primary-color);
  font-size: 17px;
}

.ticket-meta-item strong,
.ticket-step-summary__item strong,
.ticket-activity-row strong {
  color: var(--text-primary);
  font-weight: 600;
}

.ticket-meta-item__value,
.ticket-sql-file {
  gap: 6px;
  min-width: 0;
}

.ticket-meta-item__ticket-id {
  justify-content: flex-start;
}

.ticket-meta-item__copy {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 4px;
  color: var(--text-secondary);
  background: transparent;
  cursor: pointer;
}

.ticket-meta-item__copy:hover,
.ticket-meta-item__copy:focus-visible {
  color: var(--primary-color);
  background: color-mix(in srgb, var(--primary-color) 8%, transparent);
}

.ticket-meta-item__copy:focus-visible {
  outline: 2px solid color-mix(in srgb, var(--primary-color) 35%, transparent);
  outline-offset: 1px;
}

.ticket-meta-item__product-icon {
  display: block;
  flex: none;
  width: 20px;
  height: 20px;
  object-fit: contain;
}

.ticket-meta-item__database {
  display: flex;
  align-items: center;
}

.ticket-meta-item__database-icon {
  flex: none;
  line-height: 1;
}

.ticket-meta-item__database-info {
  display: flex;
  min-width: 0;
  flex-direction: column;
}

.ticket-meta-item__database-name,
.ticket-meta-item__database-path {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ticket-meta-item__database-name {
  color: var(--text-primary);
  font-size: 14px;
  font-weight: 500;
  line-height: 20px;
}

.ticket-meta-item__database-path {
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 18px;
}

.ticket-meta-item--target-database :deep(.ivu-poptip-rel) {
  display: block;
  min-width: 0;
  max-width: 100%;
}

.ticket-meta-item--description {
  min-width: 0;
}

.ticket-meta-item__description {
  display: block;
  max-width: 100%;
  line-height: 22px;
  overflow-wrap: anywhere;
}

.ticket-overview__secondary-grid > .ticket-meta-item:not(.ticket-meta-item--description) > span:last-child {
  white-space: nowrap;
}

.ticket-meta-item--description :deep(.ivu-poptip-rel) {
  display: block;
  max-width: 100%;
}

.ticket-overview__error {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 16px;
  padding: 10px 12px;
  border-radius: 6px;
  color: var(--error-color);
  background: color-mix(in srgb, var(--error-color) 6%, var(--bg-card));
}

.ticket-progress-section {
  margin-top: 12px;
}

.ticket-progress-scroll {
  width: 100%;
  overflow-x: auto;
  padding-bottom: 4px;
  scrollbar-color: var(--border-primary) transparent;
  scrollbar-width: thin;
}

.ticket-progress-scroll::-webkit-scrollbar {
  height: 6px;
}

.ticket-progress-scroll::-webkit-scrollbar-track {
  background: transparent;
}

.ticket-progress-scroll::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background: var(--border-primary);
}

.ticket-progress {
  --ticket-progress-icon-size: clamp(26px, 2.6cqw, 32px);
  --ticket-progress-content-width: clamp(104px, 11.5cqw, 140px);
  --ticket-progress-step-gap: clamp(6px, 0.8cqw, 10px);
  --ticket-progress-connector-width: clamp(16px, 3cqw, 36px);
  --ticket-progress-connector-gap: clamp(4px, 0.8cqw, 12px);

  position: relative;
  align-items: center;
  width: 100%;
  min-width: 840px;
}

.ticket-progress-step {
  position: relative;
  flex: none;
  gap: var(--ticket-progress-step-gap);
  min-width: 0;
  padding: 3px 0;
  border: 0;
  color: var(--text-secondary);
  background: transparent;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.ticket-progress-step:hover {
  background: transparent;
}

.ticket-progress-step.is-selected .ticket-progress-step__content strong,
.ticket-progress-step--active .ticket-progress-step__content strong {
  color: var(--primary-color);
}

.ticket-progress-step:focus-visible {
  outline: 2px solid var(--primary-color);
  outline-offset: 2px;
}

.ticket-progress-step__icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: var(--ticket-progress-icon-size);
  height: var(--ticket-progress-icon-size);
  border-radius: 50%;
  color: var(--text-tertiary);
  background: var(--bg-tertiary);
  font-size: clamp(15px, 1.4cqw, 17px);
}

.ticket-progress-step--finished .ticket-progress-step__icon {
  color: var(--text-inverse);
  background: var(--success-color);
}

.ticket-progress-step--active .ticket-progress-step__icon {
  color: var(--text-inverse);
  background: var(--primary-color);
  box-shadow: 0 0 0 4px color-mix(in srgb, var(--primary-color) 12%, transparent);
}

.ticket-progress-step--failed .ticket-progress-step__icon {
  color: var(--text-inverse);
  background: var(--error-color);
}

.ticket-progress-step__content {
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  width: var(--ticket-progress-content-width);
  min-width: var(--ticket-progress-content-width);
  background: transparent;
}

.ticket-progress-step__content strong {
  color: var(--text-primary);
  font-size: clamp(12px, 1.15cqw, 14px);
  font-weight: 600;
}

.ticket-progress-step__content span {
  display: block;
  max-width: 100%;
  overflow: hidden;
  color: var(--text-tertiary);
  font-size: clamp(11px, 1cqw, 12px);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ticket-progress-step__content .ticket-progress-step__handler {
  color: var(--text-secondary);
}

.ticket-progress-connector {
  flex: 1 1 var(--ticket-progress-connector-width);
  min-width: var(--ticket-progress-connector-width);
  height: 2px;
  margin: 0 var(--ticket-progress-connector-gap);
  border-radius: 1px;
  background: var(--border-primary);
}

.ticket-progress-connector.is-reached {
  background: var(--success-color);
}

.ticket-sql-section {
  padding: 16px 24px 20px;
  border: 1px solid var(--border-primary);
  border-radius: 8px;
  background: var(--bg-card);
  box-shadow: 0 2px 8px rgba(31, 41, 55, 0.05);
}

.ticket-detail-page .ticket-sql-section {
  display: flex;
  flex: 1 0 auto;
  flex-direction: column;
  min-width: 0;
  min-height: 344px;
}

.ticket-sql-section > :deep(.read-only-editor-wrapper) {
  flex: 1;
  min-height: 240px;
}

.ticket-sql-section > :deep(.read-only-editor-wrapper .read-only-editor) {
  height: 100% !important;
  min-height: 240px;
}

.ticket-step-detail {
  margin-top: 16px;
}

.page-section__title {
  position: relative;
  padding-left: 12px;
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
}

.page-section__title::before {
  position: absolute;
  top: 3px;
  bottom: 3px;
  left: 0;
  width: 3px;
  border-radius: 2px;
  background: var(--primary-color);
  content: '';
}

.ticket-step-summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 24px;
  margin-top: 8px;
  padding: 12px 0 4px;
  background: var(--bg-card);
}

.ticket-step-summary__item,
.ticket-activity-row > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.ticket-step-summary__item:nth-child(2) > strong {
  min-height: 24px;
}

.ticket-step-summary__item + .ticket-step-summary__item {
  padding-left: 24px;
  border-left: 1px solid var(--border-light);
}

.ticket-step-rejection-reason {
  display: grid;
  grid-template-columns: 40px minmax(120px, 0.8fr) minmax(240px, 2fr);
  gap: 16px;
  align-items: center;
  min-height: 72px;
  margin: 12px 0 20px;
  padding: 12px 16px;
  border: 1px solid var(--border-light);
  border-radius: 8px;
  background: var(--bg-card);
}

.ticket-step-rejection-reason__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 8px;
  color: var(--error-color);
  background: color-mix(in srgb, var(--error-color) 8%, var(--bg-card));
  font-size: 22px;
}

.ticket-step-rejection-reason > strong {
  color: var(--text-primary);
  font-weight: 500;
}

.ticket-step-rejection-reason p {
  min-width: 0;
  margin: 0;
  color: var(--text-secondary);
  line-height: 22px;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

.ticket-step-name {
  color: var(--primary-color) !important;
}

.analysis-summary-item.analysis-summary-item--table,
.analysis-summary-item.ticket-execution-card {
  overflow: hidden;
  border: 1px solid var(--border-light);
  border-radius: 8px;
  background: var(--bg-card);
}

.analysis-summary-item--table > .analysis-summary-row,
.ticket-execution-card > .ticket-execution-summary-row {
  border: 0;
  border-radius: 0;
  background: var(--bg-card);
}

.ticket-execution-card > .ticket-execution-summary-row {
  grid-template-columns: 28px 40px max-content max-content minmax(0, 1fr) auto;
}

.analysis-summary-item--table.is-expanded > .analysis-summary-row,
.ticket-execution-card.is-expanded > .ticket-execution-summary-row {
  border-radius: 0;
}

.ticket-execution-status-wrap,
.ticket-execution-context,
.ticket-execution-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px;
}

.ticket-execution-summary-row__icon {
  color: var(--info-color);
}

.ticket-execution-context {
  min-width: 0;
  align-items: flex-start;
  flex-direction: column;
  flex-wrap: nowrap;
  gap: 4px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 20px;
}

.ticket-execution-context > span {
  overflow-wrap: anywhere;
}

.ticket-execution-status,
.ticket-task-status {
  display: inline-flex;
  align-items: center;
  min-height: 24px;
  padding: 2px 8px;
  border-radius: 999px;
  color: var(--text-secondary);
  background: var(--bg-secondary);
  font-size: 12px;
  line-height: 18px;
}

.ticket-execution-status.is-FINISH,
.ticket-task-status.is-FINISH {
  color: #16845b;
  background: #edf9f4;
}

.ticket-execution-status.is-EXECUTING,
.ticket-task-status.is-EXECUTING {
  color: #1b61c9;
  background: #eef5ff;
}

.ticket-execution-status.is-FAILED,
.ticket-execution-status.is-TERMINATION,
.ticket-task-status.is-FAILED {
  color: #c53b3b;
  background: #fff1f0;
}

.ticket-execution-actions {
  flex: none;
  flex-wrap: nowrap;
  justify-content: flex-end;
  gap: 12px;
  white-space: nowrap;
}

.ticket-execution-actions :deep(.ivu-icon) {
  margin-right: 4px;
}

.ticket-execution-actions :deep(.ant-btn-link:focus-visible) {
  outline: none;
  text-decoration: underline;
  text-underline-offset: 3px;
}

.ticket-execution-table {
  overflow-x: auto;
}

.ticket-execution-progress-strip {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 16px;
  border-top: 1px solid var(--border-light);
  border-bottom: 1px solid var(--border-light);
  background: var(--bg-secondary);
  font-size: 13px;
  line-height: 20px;
}

.ticket-execution-progress-strip__summary,
.ticket-execution-progress-strip__current {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px;
  color: var(--text-primary);
}

.ticket-execution-progress-strip__meta {
  color: var(--text-secondary);
}

.ticket-execution-progress-strip__meta.is-failed {
  color: #c53b3b;
}

.ticket-execution-progress-strip__notice {
  margin-left: auto;
  color: var(--text-secondary);
  font-size: 12px;
}

.ticket-execution-progress-strip__order {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--info-color) 10%, var(--bg-card));
  color: #1b61c9;
  font-size: 12px;
  font-weight: 500;
}

.ticket-execution-progress-strip__phase {
  color: var(--text-primary);
  font-weight: 500;
}

.ticket-execution-progress-strip__detail {
  color: var(--text-secondary);
}

.ticket-execution-progress-track {
  width: 160px;
  height: 4px;
  border-radius: 2px;
  background: var(--border-light);
  overflow: hidden;
}

.ticket-execution-progress-track--inline {
  width: 140px;
  margin-top: 4px;
}

.ticket-execution-progress-track__fill {
  height: 100%;
  border-radius: 2px;
  background: #1b61c9;
  transition: width 0.2s ease;
}

.ticket-task-status-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

.ticket-task-status-cell__progress {
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 16px;
}

.ticket-export-file-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 4px 0;
}

.ticket-export-file-cell__head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ticket-export-file-cell__name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 500;
}

.ticket-export-file-status {
  display: inline-flex;
  align-items: center;
  flex: none;
  padding: 1px 8px;
  border-radius: 999px;
  color: var(--text-secondary);
  background: var(--bg-secondary);
  font-size: 12px;
  line-height: 18px;
}

.ticket-export-file-status.is-READY {
  color: #16845b;
  background: #edf9f4;
}

.ticket-export-file-cell__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 18px;
}

.ticket-export-file-progress {
  display: flex;
  flex-direction: column;
  padding: 4px 0;
}

.ticket-export-file-progress__text {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 18px;
}

.ticket-export-file-progress__phase {
  color: #1b61c9;
  font-weight: 500;
}

.ticket-export-file-empty {
  color: var(--text-secondary);
  font-size: 12px;
}

.ticket-export-download-link:hover {
  border-bottom: none;
}

.analysis-summary-row.ticket-execution-stage-row {
  grid-template-columns: 32px minmax(120px, 0.8fr) 96px minmax(200px, 2fr) 130px;
  cursor: default;

  &:hover {
    background: transparent;
  }

  .analysis-summary-row__elapsed {
    grid-column: auto;
    justify-content: flex-end;
  }

  @media (max-width: 1079px) {
    grid-template-columns: 32px minmax(0, 1fr) auto;
    gap: 8px;

    .analysis-summary-row__result,
    .analysis-summary-row__elapsed {
      grid-column: ~'2 / 4';
      justify-content: flex-start;
    }
  }
}

.ticket-approval-table :deep(.ant-table-wrapper),
.ticket-execution-table :deep(.ivu-table-wrapper-with-border),
.analysis-result-details--table :deep(.ivu-table-wrapper-with-border),
.ticket-execution-table :deep(.ant-table-wrapper),
.analysis-result-details--table :deep(.ant-table-wrapper) {
  border: 0;
  border-radius: 0;
}

.ticket-approval-table :deep(.ant-table-thead > tr > th),
.analysis-result-details--table :deep(.ant-table-thead > tr > th) {
  border-radius: 0 !important;
}

.ticket-execution-table :deep(.ivu-table::before),
.ticket-execution-table :deep(.ivu-table::after),
.analysis-result-details--table :deep(.ivu-table::before),
.analysis-result-details--table :deep(.ivu-table::after) {
  display: none;
}

.ticket-execution-table :deep(.ivu-table-border th:last-child),
.ticket-execution-table :deep(.ivu-table-border td:last-child),
.analysis-result-details--table :deep(.ivu-table-border th:last-child),
.analysis-result-details--table :deep(.ivu-table-border td:last-child) {
  border-right: 0;
}

.ticket-approval-table :deep(.ant-table-tbody > tr:last-child > td),
.ticket-execution-table :deep(.ivu-table-tbody tr:last-child td),
.analysis-result-details--table :deep(.ivu-table-tbody tr:last-child td),
.analysis-result-details--table :deep(.ant-table-tbody > tr:last-child > td) {
  border-bottom: 0 !important;
}

.ticket-execution-table :deep(.ivu-table-wrapper),
.ticket-execution-table :deep(.ant-table-wrapper) {
  min-width: 720px;
}

.ticket-execution-table :deep(.ivu-table td:nth-child(4) .ivu-table-cell) {
  font-family: ui-monospace, Menlo, Monaco, Consolas, 'Liberation Mono', monospace;
  font-size: 13px;
}

.ticket-table-pagination {
  position: sticky;
  left: 0;
  display: flex;
  justify-content: flex-end;
  border-top: 1px solid var(--border-light);
  padding: 12px 16px;
}

.analysis-summary-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 10px;
}

.analysis-summary-list .analysis-summary-row__icon {
  width: 32px;
  height: 32px;
  font-size: 18px;
}

.analysis-summary-item {
  overflow: hidden;
  border: 1px solid var(--border-light);
  border-radius: 8px;
  background: var(--bg-card);
}

.analysis-summary-row {
  display: grid;
  grid-template-columns: 28px 40px minmax(120px, 0.8fr) 96px minmax(240px, 2fr) 130px;
  gap: 16px;
  align-items: center;
  min-height: 48px;
  padding: 8px 16px;
  cursor: pointer;
}

.analysis-summary-row:hover {
  background: var(--bg-hover);
}

.analysis-summary-row:focus-visible {
  outline: 2px solid #1677ff;
  outline-offset: -2px;
}

.analysis-summary-row__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 8px;
  color: var(--info-color);
  background: color-mix(in srgb, var(--info-color) 8%, var(--bg-card));
  font-size: 22px;
}

.analysis-summary-row > strong {
  color: var(--text-primary);
  font-weight: 500;
}

.analysis-summary-row__result {
  min-width: 0;
  overflow: hidden;
  color: var(--text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.analysis-summary-row__elapsed {
  justify-content: flex-end;
  gap: 12px;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}

.analysis-summary-row__expand {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  color: var(--text-secondary);
  background: transparent;
  font-size: 18px;
  cursor: pointer;
}

.analysis-summary-row__expand:hover {
  color: var(--primary-color);
  background: var(--bg-hover);
}

.analysis-summary-row:hover .analysis-summary-row__expand {
  color: var(--primary-color);
}

.analysis-summary-row__expand :deep(.ivu-icon) {
  transition: transform 0.24s cubic-bezier(0.4, 0, 0.2, 1);
}

.analysis-summary-row__expand.is-expanded :deep(.ivu-icon) {
  transform: rotate(90deg);
}

.analysis-result-collapse {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition:
    grid-template-rows 0.32s cubic-bezier(0.4, 0, 0.2, 1),
    opacity 0.22s ease-out;
}

.analysis-result-collapse.is-expanded {
  grid-template-rows: 1fr;
  opacity: 1;
}

.analysis-result-collapse__content {
  min-height: 0;
  overflow: hidden;
}

.analysis-result-details {
  padding: 16px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-secondary);
  opacity: 0;
  transform: translateY(-6px);
  transition:
    opacity 0.24s ease-out 0.06s,
    transform 0.32s cubic-bezier(0.4, 0, 0.2, 1);
}

.analysis-result-details.analysis-result-details--table {
  padding: 0;
  border-top: 0;
  background: var(--bg-card);
  overflow-x: auto;
}

.analysis-result-details--table :deep(.ai-analysis-table.ivu-table-wrapper),
.analysis-result-details--table :deep(.ai-analysis-table.ant-table-wrapper) {
  min-width: 868px;
}

.analysis-result-collapse.is-expanded .analysis-result-details {
  opacity: 1;
  transform: translateY(0);
}

.analysis-result-details .page-panel-body {
  padding: 0;
}

.analysis-result-empty {
  min-height: 80px;
  padding: 28px 16px;
  color: var(--text-tertiary);
  text-align: center;
}

.analysis-rule-toolbar {
  display: flex;
  justify-content: flex-end;
  padding-bottom: 12px;
}

.ticket-activity-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 20px;
}

.ticket-activity-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr)) auto;
  gap: 24px;
  align-items: center;
  min-height: 60px;
  padding: 10px 16px;
  border: 1px solid var(--border-light);
  border-radius: 8px;
  background: var(--bg-card);
}

.ticket-detail-page .ticket-content {
  flex: none;
  margin: 0;
  border: 0;
  background: var(--bg-card);
  box-shadow: none;
}

.ticket-detail-page .ticket-content :deep(.ivu-card-head) {
  border-bottom: 0;
}

.ticket-sql-toolbar {
  flex: none;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 12px 24px;
  min-height: 32px;
  margin-bottom: 12px;
}

.ticket-sql-toolbar__meta,
.ticket-sql-toolbar__actions {
  flex-wrap: wrap;
  gap: 8px 16px;
}

.ticket-sql-toolbar__meta {
  min-width: 0;
}

.ticket-sql-file {
  flex-wrap: wrap;
  overflow-wrap: anywhere;
  padding: 6px 10px;
  border-radius: 6px;
  color: var(--text-secondary);
  background: var(--bg-secondary);
  font-size: 13px;
}

.ticket-sql-toolbar__actions {
  max-width: 100%;
  flex: none;
  justify-content: flex-end;
  gap: 16px;
}

.ticket-sql-toolbar__actions :deep(.ivu-icon) {
  margin-right: 5px;
}

.parse-error-msgContent {
  overflow-wrap: anywhere;
  margin-left: 0;
  color: var(--error-color);
}

@media (max-width: 1365px) {
  .ticket-overview__primary-grid,
  .ticket-overview__primary-grid.ticket-overview__primary-grid--with-target-database {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 22px;
  }

  .ticket-overview__primary-grid .ticket-meta-item:nth-child(odd) {
    padding-left: 0;
    border-left: 0;
  }

  .ticket-overview__secondary-grid,
  .ticket-overview__secondary-grid.ticket-overview__secondary-grid--with-target-database {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 22px;
  }

  .ticket-overview__secondary-grid .ticket-meta-item--description {
    grid-column: 1 / span 2;
    padding-left: 0;
    border-left: 0;
  }

  .ticket-overview__secondary-grid--with-backup .ticket-meta-item--description {
    grid-column: auto;
  }

  .ticket-overview__secondary-grid--with-backup .ticket-meta-item:nth-child(odd) {
    padding-left: 0;
    border-left: 0;
  }
}

@media (max-width: 1279px) {
  .ticket-step-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .ticket-step-summary__item:nth-child(odd) {
    padding-left: 0;
    border-left: 0;
  }

  .analysis-summary-row {
    grid-template-columns: 28px 40px minmax(120px, 1fr) 96px minmax(180px, 2fr);
  }

  .analysis-summary-row__elapsed {
    grid-column: 3 / 6;
    justify-content: flex-start;
  }
}

@media (max-width: 1079px) {
  .ticket-detail-page .ticket-detail-container {
    gap: 20px;
    padding: 12px 16px 20px;
  }

  .ticket-overview,
  .ticket-info-section,
  .ticket-progress-card,
  .ticket-sql-section,
  .ticket-auth-section {
    padding: 16px;
  }

  .ticket-overview {
    padding: 0;
  }

  .ticket-info-section__header,
  .ticket-sql-toolbar {
    align-items: flex-start;
    flex-flow: column nowrap;
  }

  .ticket-sql-toolbar__meta {
    max-width: 100%;
  }

  .ticket-info-section__heading {
    width: 100%;
  }

  .ticket-overview__actions {
    justify-content: flex-start;
  }

  .ticket-overview__primary-grid,
  .ticket-overview__primary-grid.ticket-overview__primary-grid--with-target-database,
  .ticket-overview__secondary-grid,
  .ticket-overview__secondary-grid.ticket-overview__secondary-grid--with-target-database,
  .ticket-step-summary,
  .ticket-activity-row {
    grid-template-columns: 1fr;
  }

  .ticket-step-summary__item + .ticket-step-summary__item {
    padding-left: 0;
    border-left: 0;
  }

  .ticket-step-rejection-reason {
    grid-template-columns: 40px minmax(0, 1fr);
  }

  .ticket-step-rejection-reason p {
    grid-column: 2;
  }

  .ticket-overview__primary-grid,
  .ticket-overview__secondary-grid {
    row-gap: 0;
  }

  .ticket-meta-item,
  .ticket-overview__primary-grid .ticket-meta-item:nth-child(odd),
  .ticket-overview__secondary-grid .ticket-meta-item--description {
    padding: 12px 0;
    border-top: 1px solid var(--border-light);
    border-left: 0;
  }

  .ticket-overview__secondary-grid .ticket-meta-item--description {
    grid-column: auto;
  }

  .ticket-overview__primary-grid .ticket-meta-item:first-child,
  .ticket-overview__secondary-grid .ticket-meta-item:first-child {
    padding-top: 0;
    border-top: 0;
  }

  .analysis-summary-row {
    grid-template-columns: 28px 40px 1fr auto;
  }

  .ticket-execution-card > .ticket-execution-summary-row {
    grid-template-columns: 28px 32px minmax(0, 1fr) auto;
    gap: 8px;
  }

  .analysis-summary-row__result,
  .analysis-summary-row__elapsed {
    grid-column: ~'3 / 5';
    justify-content: flex-start;
  }

  .analysis-summary-row__result {
    white-space: normal;
  }

  .ticket-sql-toolbar__actions {
    justify-content: flex-start;
  }

  .ticket-execution-context,
  .ticket-execution-actions {
    grid-column: ~'3 / -1';
  }

  .ticket-execution-actions {
    width: auto;
    flex-wrap: wrap;
    justify-content: flex-start;
    white-space: normal;
  }

  .ticket-execution-progress-strip__notice {
    margin-left: 0;
  }

  .ticket-execution-progress-track {
    width: 100%;
    max-width: 200px;
  }

  .ticket-auth-record__meta,
  .ticket-auth-record__permissions {
    grid-template-columns: 1fr;
  }

  .ticket-auth-record__meta {
    gap: 14px;
  }

  .ticket-auth-record__permissions {
    gap: 8px;
  }

  .ticket-auth-record__permissions-title {
    padding-top: 0;
  }
}

@media (max-width: 767px) {
  .ticket-detail-page .ticket-detail-container {
    padding-right: 12px;
    padding-left: 12px;
  }

  .analysis-summary-row[role='button'] {
    grid-template-columns: 28px 32px minmax(0, 1fr) auto;
    gap: 8px 6px;
    padding-inline: 6px;
  }

  .ticket-execute-config .analysis-summary-row__result {
    grid-column: ~'3 / 5';
  }

  .ticket-execution-context,
  .ticket-execution-actions {
    grid-column: ~'1 / -1';
  }

  .ticket-info-section__heading {
    align-items: flex-start;
    flex-direction: column;
    gap: 4px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .analysis-result-collapse,
  .analysis-result-details,
  .analysis-summary-row__expand :deep(.ivu-icon),
  .ticket-execution-progress-track__fill {
    transition-duration: 0.01ms;
  }
}

[data-theme='dark'] .ticket-meta-item__product-icon {
  filter: brightness(0) invert(1);
}

.ai-severity-pill {
  display: inline-flex;
  align-items: center;
  padding: 1px 7px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 500;
  line-height: 18px;
}

.ai-severity-pill.is-high {
  color: #d93025;
  background: rgba(217, 48, 37, 0.1);
}

.ai-severity-pill.is-medium {
  color: #d48806;
  background: rgba(250, 173, 20, 0.14);
}

.ai-severity-pill.is-low {
  color: #1890ff;
  background: rgba(24, 144, 255, 0.1);
}

.ai-severity-pill.is-info {
  color: var(--text-secondary, #515a6e);
  background: rgba(128, 134, 149, 0.12);
}

.ai-table-obj {
  font-size: 12px;
  font-family: monospace;
  word-break: break-all;
}

.ai-table-obj-line {
  font-size: 12px;
  line-height: 20px;
  height: 20px;
  font-family: monospace;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ai-table-sql-preview {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  overflow: hidden;
  text-overflow: ellipsis;
  word-break: normal;
  overflow-wrap: anywhere;
  font-size: 12px;
  line-height: 1.5;
  font-family: monospace;
  cursor: pointer;
  color: var(--text-primary, #17233d);
}

.ai-table-sql-preview:hover {
  color: #19be6b;
}

.ai-sql-modal-content {
  margin: 0;
  padding: 12px;
  max-height: 60vh;
  overflow: auto;
  white-space: pre-wrap;
  word-break: normal;
  overflow-wrap: anywhere;
  font-size: 12px;
  line-height: 1.55;
  font-family: monospace;
  border-radius: 6px;
  background: var(--bg-subtle, rgba(0, 0, 0, 0.03));
  border: 1px solid var(--border-color, #e8eaec);
}

.ai-table-category {
  font-size: 12px;
  color: var(--text-primary, #17233d);
}

.ai-table-overall {
  font-size: 12px;
  line-height: 1.5;
  color: var(--text-primary, #17233d);
}

.ai-table-detail-btn {
  padding: 0 4px;
  color: #19be6b;
}

.ai-table-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary, #17233d);
}

.ai-table-diagnosis__reason {
  font-size: 12px;
  line-height: 1.5;
  color: var(--text-secondary, #515a6e);
}

.ai-table-suggestion {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  line-height: 1.5;
}

.ai-table-suggestion__sql {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 6px;
  padding: 4px 6px;
  border-radius: 4px;
  background: var(--bg-subtle, rgba(0, 0, 0, 0.03));
}

.ai-table-suggestion__sql pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
  line-height: 1.4;
  flex: 1;
}

.ai-table-suggestion__copy {
  flex-shrink: 0;
  padding: 0 4px;
}
</style>
