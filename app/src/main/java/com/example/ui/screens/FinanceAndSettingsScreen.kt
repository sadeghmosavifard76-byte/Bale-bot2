package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.data.local.CustomerRecord
import com.example.data.local.OrderRecord
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.CrmCustomerThread
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.ui.ServerOrdersUiState
import com.example.ui.components.CompactNavItem
import com.example.ui.components.CompactWrappingTabBar
import com.example.ui.components.FinancialLedgerSection

/**
 * Tab 4 — سفارش‌ها (Bazoyar 5-Tab Spec):
 * 0: سفارش و پرداخت (Server orders `GET /api/orders`, Invoices, Payment links & 8 Gateways)
 * 1: تأیید رسید (Receipt approvals & Financial Ledger events)
 *
 * (Voice & Bot Settings now live cleanly in Tab 5: تنظیمات.)
 */
@Composable
fun FinanceAndSettingsScreen(
    links: List<PaymentLink>,
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    settings: BotSettings,
    isBusy: Boolean,
    onCreateLink: (PaymentLink) -> Unit,
    onMarkStatus: (String, PaymentStatus) -> Unit,
    onAdvanceOrderStatus: (PaymentLink, PaymentStatus, String) -> Unit,
    onDeleteLink: (String) -> Unit,
    onSendToBale: (PaymentLink) -> Unit,
    onOpenBotSettings: () -> Unit,
    financialEvents: List<FinancialEventEntity> = emptyList(),
    orders: List<OrderRecord> = emptyList(),
    customersMap: Map<String, CustomerRecord> = emptyMap(),
    onChangeFinancialEventStatus: (String, String) -> Unit = { _, _ -> },
    onApproveReceipt: (FinancialEventEntity) -> Unit = {},
    onRejectReceipt: (FinancialEventEntity, String) -> Unit = { _, _ -> },
    serverOrdersState: ServerOrdersUiState = ServerOrdersUiState.Idle,
    onRefreshServerOrders: () -> Unit = {}
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }

    BackHandler(enabled = selectedSubTab != 0) {
        selectedSubTab = 0
    }

    val pendingReceipts = remember(financialEvents) {
        financialEvents.count {
            it.financeStatus == FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL ||
                (it.eventType == FinancialEventEntity.EVENT_RECEIPT_SUBMITTED &&
                    !it.receiptApproved &&
                    it.financeStatus != FinancialEventEntity.STATUS_PAID &&
                    it.financeStatus != FinancialEventEntity.STATUS_RECEIPT_REJECTED)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactWrappingTabBar(
            items = listOf(
                CompactNavItem(
                    id = "0",
                    label = stringResource(R.string.orders_tab_list),
                    icon = Icons.Default.CreditCard,
                    badgeCount = links.size,
                    testTag = "orders_subtab_list"
                ),
                CompactNavItem(
                    id = "1",
                    label = if (pendingReceipts > 0) "تأیید رسید" else "رسیدها و مالی",
                    icon = Icons.Default.ReceiptLong,
                    badgeCount = if (pendingReceipts > 0) pendingReceipts else financialEvents.size,
                    testTag = "orders_subtab_ledger"
                )
            ),
            selectedId = selectedSubTab.toString(),
            onSelect = { selectedSubTab = it.toIntOrNull() ?: 0 },
            containerTag = "orders_subtab_bar"
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
        ) {
            when (selectedSubTab) {
                0 -> PaymentsScreen(
                    links = links,
                    products = products,
                    contacts = contacts,
                    crmThreads = crmThreads,
                    settings = settings,
                    isBusy = isBusy,
                    onCreateLink = onCreateLink,
                    onMarkStatus = onMarkStatus,
                    onAdvanceOrderStatus = onAdvanceOrderStatus,
                    onDeleteLink = onDeleteLink,
                    onSendToBale = onSendToBale,
                    onOpenBotSettings = onOpenBotSettings,
                    serverOrdersState = serverOrdersState,
                    onRefreshServerOrders = onRefreshServerOrders
                )

                else -> FinancialLedgerSection(
                    events = financialEvents,
                    orders = orders,
                    customersMap = customersMap,
                    isBusy = isBusy,
                    onChangeStatus = onChangeFinancialEventStatus,
                    onApproveReceipt = onApproveReceipt,
                    onRejectReceipt = onRejectReceipt
                )
            }
        }
    }
}
