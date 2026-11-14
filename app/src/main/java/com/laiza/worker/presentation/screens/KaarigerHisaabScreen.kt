package com.laiza.worker.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.laiza.worker.R
import com.laiza.worker.core.utils.DateFormatter
import com.laiza.worker.core.utils.formatIndianRupee
import com.laiza.worker.core.utils.phonesMatch
import com.laiza.worker.domain.hisaab.isArchivedKaarigerBill
import com.laiza.worker.domain.hisaab.liveKharchaCarryIn
import com.laiza.worker.domain.hisaab.orderAddBalance
import com.laiza.worker.domain.hisaab.orderClosingBalance
import com.laiza.worker.domain.hisaab.orderKharchaBalance
import com.laiza.worker.domain.hisaab.orderWeekKharchaDue
import com.laiza.worker.domain.hisaab.pickLiveKaarigerBill
import com.laiza.worker.domain.hisaab.previousKaarigerBill
import com.laiza.worker.domain.models.KaarigerOrder
import com.laiza.worker.domain.models.KaarigerOrderPayment
import com.laiza.worker.domain.models.OrderRepair
import com.laiza.worker.domain.models.OrderStatus
import com.laiza.worker.presentation.components.KaarigerPaymentTimeline
import com.laiza.worker.presentation.components.KaarigerPreviousHisaabPanel
import com.laiza.worker.presentation.components.formatOrderDate
import com.laiza.worker.presentation.components.labeledKaarigerPayments
import com.laiza.worker.presentation.viewmodels.AuthViewModel
import com.laiza.worker.presentation.viewmodels.OrderViewModel

private val Amber = Color(0xFFB45309)
private val AmberSoft = Color(0xFFFEF3C7)
private val Jade = Color(0xFF047857)
private val JadeSoft = Color(0xFFD1FAE5)

/**
 * Mera Hisaab — mirrors admin Remaining + Kharcha box + Previous bills.
 */
@Composable
fun KaarigerHisaabScreen(
    authViewModel: AuthViewModel = hiltViewModel(),
    orderViewModel: OrderViewModel = hiltViewModel()
) {
    val session by authViewModel.userSession.collectAsState()
    val orders by orderViewModel.kaarigerOrders.collectAsState()
    val payments by orderViewModel.kaarigerPayments.collectAsState()
    val repairs by orderViewModel.kaarigerRepairs.collectAsState()
    val kaarigers by orderViewModel.kaarigers.collectAsState()
    var showPayments by remember { mutableStateOf(false) }

    LaunchedEffect(session?.phone) {
        session?.phone?.let { orderViewModel.loadKaarigerData(it) }
    }

    val currentKaariger by orderViewModel.currentKaariger.collectAsState()
    val me = currentKaariger ?: remember(kaarigers, session?.phone) {
        kaarigers.find { phonesMatch(it.phone, session?.phone) }
    }
    val ledgerLabels = HisaabLedgerLabels(
        opening = stringResource(R.string.kaariger_ledger_opening),
        oldKharcha = stringResource(R.string.kaariger_ledger_old_kharcha),
        bill = stringResource(R.string.kaariger_ledger_bill),
        weekKharcha = stringResource(R.string.kaariger_ledger_week_kharcha),
        paidRemaining = stringResource(R.string.kaariger_ledger_paid_remaining),
        repairingNamed = stringResource(R.string.kaariger_ledger_repairing_named),
        repairing = stringResource(R.string.kaariger_ledger_repairing),
        credit = stringResource(R.string.kaariger_ledger_credit),
        orderFallback = stringResource(R.string.kaariger_order_fallback)
    )
    val summary = remember(me, orders, payments, repairs, ledgerLabels) {
        buildKaarigerHisaabSummary(
            openingBalance = me?.openingBalance ?: 0.0,
            oldKharcha = me?.oldKharcha ?: 0.0,
            creditBalance = me?.creditBalance ?: 0.0,
            orders = orders,
            payments = payments,
            repairs = repairs,
            labels = ledgerLabels
        )
    }

    val openingLabel = stringResource(R.string.kaariger_payment_opening_product)
    val creditLabel = stringResource(R.string.kaariger_payment_credit_product)
    val allPayments = remember(payments, orders, openingLabel, creditLabel) {
        labeledKaarigerPayments(
            payments = payments,
            orders = orders,
            openingLabel = openingLabel,
            creditLabel = creditLabel
        )
    }

    val previousBills = remember(orders) {
        val live = pickLiveKaarigerBill(orders)
        orders
            .filter { it.id != live?.id && !isArchivedKaarigerBill(it.status) }
            .sortedByDescending { it.createdAt }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            stringResource(R.string.kaariger_hisaab_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        HisaabEquationCard(
            summary = summary,
            payments = payments,
            orders = orders
        )

        if (summary.orderLines.isNotEmpty()) {
            Text(
                stringResource(R.string.kaariger_hisaab_this_week_title),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
            summary.orderLines.forEach { line ->
                OrderHisaabLineCard(line)
            }
        } else if (
            summary.runningBalance <= 0.0 &&
            summary.totalRemaining <= 0.0 &&
            allPayments.isEmpty() &&
            previousBills.isEmpty()
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.kaariger_hisaab_empty),
                    modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (previousBills.isNotEmpty()) {
            Text(
                stringResource(R.string.kaariger_hisaab_previous_bills_title),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
            previousBills.forEach { order ->
                PreviousBillCard(
                    order = order,
                    payments = payments.filter { it.orderId == order.id },
                    repairs = repairs
                )
            }
        }

        if (showPayments) {
            OutlinedButton(
                onClick = { showPayments = false },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.kaariger_hisaab_hide_payments))
            }
            Text(
                stringResource(R.string.kaariger_hisaab_all_payments),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
            KaarigerPaymentTimeline(allPayments)
        } else if (allPayments.isNotEmpty()) {
            Button(
                onClick = { showPayments = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Jade)
            ) {
                Text(
                    stringResource(
                        R.string.kaariger_hisaab_show_payments,
                        allPayments.size
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

internal data class KaarigerOrderHisaabLine(
    val orderId: String,
    val productName: String,
    val weekLabel: String,
    val productsTotal: Double,
    val deductions: Double,
    val repair: Double,
    val weekKharcha: Double,
    val kharchaCarryIn: Double,
    val unpaidCarry: Double,
    val totalBudget: Double,
    val paidCash: Double,
    val priorOverpay: Double,
    val paid: Double,
    val kharchaRemaining: Double,
    val createdAt: Long
)

internal data class RemainingLedgerLine(
    val title: String,
    val subtitle: String? = null,
    val delta: Double,
    val remainingAfter: Double
)

internal data class HisaabLedgerLabels(
    val opening: String,
    val oldKharcha: String,
    val bill: String,
    val weekKharcha: String,
    val paidRemaining: String,
    val repairingNamed: String,
    val repairing: String,
    val credit: String,
    val orderFallback: String
)

internal data class KaarigerHisaabSummary(
    val runningBalance: Double,
    val weekKharcha: Double,
    val weekKharchaBudget: Double,
    val unpaidCarryForward: Double,
    val totalEffectiveBudget: Double,
    val weekKharchaPaidCash: Double,
    val priorOverpayApplied: Double,
    val weekKharchaPaid: Double,
    val standaloneRepair: Double,
    val creditApplied: Double,
    val totalRemaining: Double,
    val surplusCredit: Double,
    val orderLines: List<KaarigerOrderHisaabLine>,
    val activeOrderIds: Set<String>,
    val remainingLedger: List<RemainingLedgerLine>
)

private fun isOpeningPayment(p: KaarigerOrderPayment): Boolean {
    val remarks = (p.remarks ?: "").lowercase()
    if (remarks.contains("carried as credit") || remarks.contains("credit carried")) return false
    return p.orderId == "__opening__" ||
        remarks.contains("opening balance") ||
        remarks.contains("old remaining")
}

private fun isCreditPayment(p: KaarigerOrderPayment): Boolean {
    val remarks = (p.remarks ?: "").lowercase()
    return remarks.contains("carried as credit") || remarks.contains("credit carried")
}

private fun isOldKharchaPayment(p: KaarigerOrderPayment): Boolean {
    if (isCreditPayment(p)) return false
    val remarks = (p.remarks ?: "").lowercase()
    return p.orderId == "__old_kharcha__" ||
        remarks.contains("old kharcha") ||
        remarks.contains("carried kharcha")
}

private fun paymentSortKey(p: KaarigerOrderPayment): Long {
    if (p.createdAt > 0L) return p.createdAt
    return 0L
}

internal fun buildKaarigerHisaabSummary(
    openingBalance: Double,
    oldKharcha: Double = 0.0,
    creditBalance: Double,
    orders: List<KaarigerOrder>,
    payments: List<KaarigerOrderPayment>,
    repairs: List<OrderRepair>?,
    labels: HisaabLedgerLabels
): KaarigerHisaabSummary {
    val usable = orders.filter { !isArchivedKaarigerBill(it.status) }
    val liveBill = pickLiveKaarigerBill(orders)
    val previousBill = previousKaarigerBill(orders, liveBill)
    val paidByOrder = mutableMapOf<String, Double>()
    payments.forEach { p ->
        if (isOpeningPayment(p) || isCreditPayment(p) || isOldKharchaPayment(p)) return@forEach
        paidByOrder[p.orderId] = (paidByOrder[p.orderId] ?: 0.0) + p.amount
    }
    val active = listOfNotNull(liveBill)
    val effectiveOpening = if (openingBalance != 0.0) openingBalance else (liveBill?.closingAtCreation ?: 0.0)
    val running = effectiveOpening + oldKharcha.coerceAtLeast(0.0)
    val credit = creditBalance.coerceAtLeast(0.0)

    val orderLines = active.map { order ->
        val orderPayments = payments.filter {
            it.orderId == order.id && !isOpeningPayment(it) && !isCreditPayment(it) && !isOldKharchaPayment(it)
        }
        val orderRepairs = (repairs ?: emptyList()).filter {
            it.orderId == order.id && it.isApproved
        }
        val paidCash = orderPayments.sumOf { it.amount }
        val carryIn = liveKharchaCarryIn(
            order,
            previousBill,
            paidByOrder[previousBill?.id] ?: 0.0
        )
        val priorOverpay = carryIn.coerceAtLeast(0.0)
        val unpaidCarry = (-carryIn).coerceAtLeast(0.0)
        val productsTotal = if (order.productsTotal > 0) {
            order.productsTotal
        } else {
            order.originalDealAmount ?: order.totalDealAmount
        }
        val rawDeductions = if (order.rawMaterialDeductions.isNotEmpty()) {
            order.rawMaterialDeductions.sumOf { it.totalAmount }
        } else {
            order.rawMaterialDeductionsTotal.coerceAtLeast(0.0)
        }
        val deductions = (order.materialDeductionsTotal + rawDeductions).coerceAtLeast(0.0)
        val repair = orderRepairs.sumOf { it.totalRepairCost }
        val weekDue = orderWeekKharchaDue(order)
        val totalBudget = weekDue + unpaidCarry
        val kharchaRemaining = orderKharchaBalance(order.copy(kharchaCarryIn = carryIn), paidCash)
        KaarigerOrderHisaabLine(
            orderId = order.id,
            productName = order.productName.ifBlank { labels.orderFallback },
            weekLabel = order.displayWeekLabel(),
            productsTotal = productsTotal,
            deductions = deductions,
            repair = repair,
            weekKharcha = weekDue,
            kharchaCarryIn = carryIn,
            unpaidCarry = unpaidCarry,
            totalBudget = totalBudget,
            paidCash = paidCash,
            priorOverpay = priorOverpay,
            paid = paidCash + priorOverpay,
            kharchaRemaining = kharchaRemaining,
            createdAt = order.createdAt
        )
    }

    val weekKharcha = orderLines.sumOf { it.kharchaRemaining }
    val weekKharchaBudget = orderLines.sumOf { it.weekKharcha }
    val unpaidCarryForward = orderLines.sumOf { it.unpaidCarry }
    val totalEffectiveBudget = orderLines.sumOf { it.totalBudget }
    val weekKharchaPaidCash = orderLines.sumOf { it.paidCash }
    val priorOverpayApplied = orderLines.sumOf { it.priorOverpay }
    val weekKharchaPaid = weekKharchaPaidCash + priorOverpayApplied
    val standaloneRepair = (repairs ?: emptyList())
        .filter { it.countsAgainstRemaining }
        .sumOf { it.totalRepairCost }
    val afterRepairs = running - standaloneRepair
    val creditApplied = minOf(credit, afterRepairs.coerceAtLeast(0.0))
    val totalRemaining = afterRepairs - creditApplied
    val surplusCredit = (credit - afterRepairs).coerceAtLeast(0.0)

    val remainingLedger = buildRemainingLedgerLines(
        openingBalance = openingBalance,
        oldKharcha = oldKharcha.coerceAtLeast(0.0),
        orders = usable.sortedBy { it.createdAt },
        payments = payments,
        repairs = repairs,
        standaloneRepair = standaloneRepair,
        creditApplied = creditApplied,
        liveRemaining = totalRemaining,
        labels = labels
    )

    return KaarigerHisaabSummary(
        runningBalance = running,
        weekKharcha = weekKharcha,
        weekKharchaBudget = weekKharchaBudget,
        unpaidCarryForward = unpaidCarryForward,
        totalEffectiveBudget = totalEffectiveBudget,
        weekKharchaPaidCash = weekKharchaPaidCash,
        priorOverpayApplied = priorOverpayApplied,
        weekKharchaPaid = weekKharchaPaid,
        standaloneRepair = standaloneRepair,
        creditApplied = creditApplied,
        totalRemaining = totalRemaining,
        surplusCredit = surplusCredit,
        orderLines = orderLines,
        activeOrderIds = active.map { it.id }.toSet(),
        remainingLedger = remainingLedger
    )
}

private fun buildRemainingLedgerLines(
    openingBalance: Double,
    oldKharcha: Double,
    orders: List<KaarigerOrder>,
    payments: List<KaarigerOrderPayment>,
    repairs: List<OrderRepair>?,
    standaloneRepair: Double,
    creditApplied: Double,
    liveRemaining: Double,
    labels: HisaabLedgerLabels
): List<RemainingLedgerLine> {
    val openingPays = payments.filter { isOpeningPayment(it) }
    val openingPaidTotal = openingPays.sumOf { it.amount.coerceAtLeast(0.0) }
    val billNet = orders.sumOf { orderAddBalance(it, repairs) - it.kharchaGiven.coerceAtLeast(0.0) }
    val creditSettledOnBills = orders.sumOf { it.creditApplied?.coerceAtLeast(0.0) ?: 0.0 }
    val foldTotal = orders.sumOf { it.kharchaCarriedForward.coerceAtLeast(0.0) }
    val startOpening = openingBalance + openingPaidTotal - billNet + creditSettledOnBills - foldTotal

    val lines = mutableListOf<RemainingLedgerLine>()
    var remaining = 0.0

    remaining = startOpening
    lines += RemainingLedgerLine(
        title = labels.opening,
        delta = startOpening,
        remainingAfter = remaining
    )
    if (oldKharcha > 0.0) {
        remaining += oldKharcha
        lines += RemainingLedgerLine(
            title = labels.oldKharcha,
            delta = oldKharcha,
            remainingAfter = remaining
        )
    }

    data class Ev(val at: Long, val id: String, val build: (Double) -> Pair<RemainingLedgerLine, Double>)
    val events = mutableListOf<Ev>()

    orders.forEachIndexed { i, order ->
        val t = if (order.createdAt > 0L) order.createdAt else i.toLong()
        val add = orderAddBalance(order, repairs)
        val week = order.displayWeekLabel()
        if (add != 0.0) {
            events += Ev(t, "add-${order.id}") { rem ->
                val next = rem + add
                val createdLabel = if (order.createdAt > 0L) {
                    DateFormatter.formatEpochToDisplayDate(order.createdAt)
                } else {
                    ""
                }
                val product = order.productName.takeIf { it.isNotBlank() }.orEmpty()
                val subtitle = listOf(createdLabel, product).filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { null }
                RemainingLedgerLine(
                    title = java.lang.String.format(java.util.Locale.getDefault(), labels.bill, week),
                    subtitle = subtitle,
                    delta = add,
                    remainingAfter = next
                ) to next
            }
        }
        val kh = order.kharchaGiven.coerceAtLeast(0.0)
        if (kh > 0.0) {
            events += Ev(t + 1, "kh-${order.id}") { rem ->
                val next = rem - kh
                RemainingLedgerLine(
                    title = java.lang.String.format(java.util.Locale.getDefault(), labels.weekKharcha, week),
                    delta = -kh,
                    remainingAfter = next
                ) to next
            }
        }
        val settled = order.creditApplied?.coerceAtLeast(0.0) ?: 0.0
        if (settled > 0.0) {
            events += Ev(t + 2, "credit-${order.id}") { rem ->
                val next = rem - settled
                RemainingLedgerLine(
                    title = labels.credit,
                    subtitle = week,
                    delta = -settled,
                    remainingAfter = next
                ) to next
            }
        }
    }

    openingPays.forEach { p ->
        val amt = p.amount.coerceAtLeast(0.0)
        if (amt <= 0.0) return@forEach
        events += Ev(paymentSortKey(p), "pay-${p.id}") { rem ->
            val next = rem - amt
            val whenLabel = listOf(p.date, p.time).filter { it.isNotBlank() }.joinToString(" · ")
            RemainingLedgerLine(
                title = labels.paidRemaining,
                subtitle = whenLabel.ifBlank { null },
                delta = -amt,
                remainingAfter = next
            ) to next
        }
    }

    events.sortedWith(compareBy({ it.at }, { it.id })).forEach { ev ->
        val (line, next) = ev.build(remaining)
        remaining = next
        lines += line
    }

    val approvedStandaloneRepairs = (repairs ?: emptyList()).filter { it.countsAgainstRemaining }
    if (approvedStandaloneRepairs.isNotEmpty()) {
        approvedStandaloneRepairs.forEach { r ->
            remaining -= r.totalRepairCost
            val sub = if (r.faultyQuantity > 0) "${r.faultyQuantity} × ₹${r.faultyPricePerPiece.toInt()}" else null
            lines += RemainingLedgerLine(
                title = java.lang.String.format(
                    java.util.Locale.getDefault(),
                    labels.repairingNamed,
                    r.productName
                ),
                subtitle = sub,
                delta = -r.totalRepairCost,
                remainingAfter = remaining
            )
        }
    } else if (standaloneRepair > 0.0) {
        remaining -= standaloneRepair
        lines += RemainingLedgerLine(
            title = labels.repairing,
            delta = -standaloneRepair,
            remainingAfter = remaining
        )
    }
    if (creditApplied > 0.0) {
        remaining -= creditApplied
        lines += RemainingLedgerLine(
            title = labels.credit,
            delta = -creditApplied,
            remainingAfter = remaining
        )
    }

    // Align last line to live Remaining if float drift
    if (lines.isNotEmpty() && kotlin.math.abs(lines.last().remainingAfter - liveRemaining) > 0.5) {
        lines[lines.lastIndex] = lines.last().copy(remainingAfter = liveRemaining)
    }
    return lines
}

@Composable
private fun HisaabEquationCard(
    summary: KaarigerHisaabSummary,
    payments: List<KaarigerOrderPayment>,
    orders: List<KaarigerOrder>
) {
    var showRemaining by remember { mutableStateOf(false) }
    var showKharcha by remember { mutableStateOf(false) }

    val weekPayments = remember(payments, summary.activeOrderIds) {
        payments
            .filter {
                it.orderId in summary.activeOrderIds &&
                    !isOpeningPayment(it) &&
                    !isCreditPayment(it)
            }
            .sortedWith(compareBy({ it.date }, { it.time }))
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = {
                    showRemaining = !showRemaining
                    if (showRemaining) showKharcha = false
                },
                shape = RoundedCornerShape(16.dp),
                color = AmberSoft,
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        stringResource(R.string.kaariger_hisaab_total_remaining),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        color = Amber
                    )
                    Text(
                        formatIndianRupee(summary.totalRemaining),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        color = Amber
                    )
                }
            }
            Surface(
                onClick = {
                    showKharcha = !showKharcha
                    if (showKharcha) showRemaining = false
                },
                shape = RoundedCornerShape(16.dp),
                color = JadeSoft,
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        stringResource(R.string.kaariger_hisaab_kharcha_label),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        color = Jade
                    )
                    Text(
                        formatIndianRupee(summary.weekKharcha),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        color = Jade
                    )
                }
            }
        }

        if (showRemaining) {
            RemainingBreakdownPanel(summary)
        }

        if (showKharcha) {
            KharchaBreakdownPanel(summary, weekPayments)
        }

        if (summary.totalRemaining <= 0.0 && summary.surplusCredit > 0.0) {
            Text(
                stringResource(
                    R.string.kaariger_hisaab_surplus_credit,
                    formatIndianRupee(summary.surplusCredit)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = Jade,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun RemainingBreakdownPanel(summary: KaarigerHisaabSummary) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = AmberSoft,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.kaariger_hisaab_remaining_breakdown_title),
                fontWeight = FontWeight.Bold,
                color = Amber
            )
            if (summary.remainingLedger.isEmpty()) {
                HisaabRow(
                    label = stringResource(R.string.kaariger_hisaab_running_balance),
                    value = formatIndianRupee(summary.runningBalance),
                    valueColor = Amber
                )
                if (summary.standaloneRepair > 0.0) {
                    HisaabRow(
                        label = stringResource(R.string.kaariger_hisaab_repair_label),
                        value = "−${formatIndianRupee(summary.standaloneRepair)}",
                        valueColor = Color(0xFFB91C1C)
                    )
                }
                if (summary.creditApplied > 0.0) {
                    HisaabRow(
                        label = stringResource(R.string.kaariger_hisaab_credit_label),
                        value = "−${formatIndianRupee(summary.creditApplied)}",
                        valueColor = Jade
                    )
                }
            } else {
                summary.remainingLedger.forEach { line ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        HisaabRow(
                            label = line.title,
                            value = when {
                                line.delta > 0 -> "+${formatIndianRupee(line.delta)}"
                                line.delta < 0 -> "−${formatIndianRupee(kotlin.math.abs(line.delta))}"
                                else -> "—"
                            },
                            valueColor = when {
                                line.delta > 0 -> Jade
                                line.delta < 0 -> Color(0xFFB91C1C)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (!line.subtitle.isNullOrBlank()) {
                            Text(
                                line.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            stringResource(
                                R.string.kaariger_hisaab_remaining_after,
                                formatIndianRupee(line.remainingAfter)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Amber
                        )
                    }
                    HorizontalDivider(color = Color(0xFFFCD34D).copy(alpha = 0.5f))
                }
            }
            HorizontalDivider(color = Color(0xFFFCD34D))
            HisaabRow(
                label = stringResource(R.string.kaariger_hisaab_total_remaining),
                value = formatIndianRupee(summary.totalRemaining),
                valueColor = Amber,
                bold = true
            )
        }
    }
}

@Composable
private fun KharchaBreakdownPanel(
    summary: KaarigerHisaabSummary,
    weekPayments: List<KaarigerOrderPayment>
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JadeSoft,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.kaariger_hisaab_kharcha_breakup_title),
                fontWeight = FontWeight.Bold,
                color = Jade
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiniStat(
                    label = if (summary.unpaidCarryForward > 0.0) {
                        stringResource(R.string.kaariger_hisaab_total_kharcha_budget)
                    } else {
                        stringResource(R.string.kaariger_hisaab_kharcha_budget)
                    },
                    value = formatIndianRupee(summary.totalEffectiveBudget),
                    modifier = Modifier.weight(1f)
                )
                MiniStat(
                    label = stringResource(R.string.kaariger_hisaab_kharcha_paid_total),
                    value = formatIndianRupee(summary.weekKharchaPaid),
                    modifier = Modifier.weight(1f)
                )
                MiniStat(
                    label = if (summary.weekKharcha < 0) {
                        stringResource(R.string.kaariger_hisaab_kharcha_extra)
                    } else {
                        stringResource(R.string.kaariger_hisaab_kharcha_left)
                    },
                    value = formatIndianRupee(summary.weekKharcha),
                    modifier = Modifier.weight(1f)
                )
            }

            if (summary.unpaidCarryForward > 0.0) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HisaabRow(
                            label = stringResource(R.string.kaariger_hisaab_this_week_budget),
                            value = formatIndianRupee(summary.weekKharchaBudget),
                            valueColor = Color(0xFF065F46)
                        )
                        HisaabRow(
                            label = stringResource(R.string.kaariger_hisaab_unpaid_carry),
                            value = "+${formatIndianRupee(summary.unpaidCarryForward)}",
                            valueColor = Amber,
                            bold = true
                        )
                        HorizontalDivider(color = Color(0xFFA7F3D0))
                        HisaabRow(
                            label = stringResource(R.string.kaariger_hisaab_total_kharcha_budget),
                            value = formatIndianRupee(summary.totalEffectiveBudget),
                            valueColor = Jade,
                            bold = true
                        )
                        Text(
                            stringResource(
                                R.string.kaariger_hisaab_unpaid_carry_hint,
                                formatIndianRupee(summary.weekKharchaBudget),
                                formatIndianRupee(summary.unpaidCarryForward),
                                formatIndianRupee(summary.totalEffectiveBudget)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF065F46)
                        )
                    }
                }
            }

            if (summary.priorOverpayApplied > 0.0) {
                HisaabRow(
                    label = stringResource(R.string.kaariger_hisaab_prior_overpay),
                    value = "−${formatIndianRupee(summary.priorOverpayApplied)}",
                    valueColor = Jade
                )
            }
            HorizontalDivider(color = Color(0xFFA7F3D0))
            Text(
                stringResource(R.string.kaariger_hisaab_kharcha_payments_title),
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF065F46)
            )
            if (weekPayments.isEmpty() && summary.priorOverpayApplied <= 0.0) {
                Text(
                    stringResource(R.string.kaariger_hisaab_kharcha_no_payments),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF065F46)
                )
            } else {
                weekPayments.forEach { p ->
                    HisaabRow(
                        label = listOf(p.date, p.time).filter { it.isNotBlank() }.joinToString(" · "),
                        value = "−${formatIndianRupee(p.amount)}",
                        valueColor = Jade
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.85f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(value, fontWeight = FontWeight.Bold, color = Jade, fontSize = 14.sp)
        }
    }
}

@Composable
private fun PreviousBillCard(
    order: KaarigerOrder,
    payments: List<KaarigerOrderPayment>,
    repairs: List<OrderRepair>?
) {
    var expanded by remember(order.id) { mutableStateOf(false) }
    val week = order.displayWeekLabel()
    val add = orderAddBalance(order, repairs)
    val budget = order.kharchaGiven.coerceAtLeast(0.0)
    val closingSnap = order.closingAtCreation
    val opening = order.openingAtCreation
        ?: if (closingSnap != null) {
            closingSnap - add + budget + (order.creditApplied?.coerceAtLeast(0.0) ?: 0.0)
        } else {
            0.0
        }
    val closing = orderClosingBalance(order, repairs)

    Surface(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(week, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            formatOrderDate(order.createdAt).takeIf { it != "—" },
                            order.productName.takeIf { it.isNotBlank() },
                            stringResource(R.string.kaariger_previous_hisaab_badge)
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        stringResource(R.string.kaariger_hisaab_outstanding_after),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatIndianRupee(closing),
                        fontWeight = FontWeight.ExtraBold,
                        color = Amber
                    )
                }
            }

            if (expanded) {
                HorizontalDivider()
                KaarigerPreviousHisaabPanel(
                    order = order,
                    payments = payments,
                    repairs = repairs,
                    showHeader = false
                )
            }
        }
    }
}

@Composable
private fun OrderHisaabLineCard(line: KaarigerOrderHisaabLine) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    line.weekLabel,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall
                )
                val orderFallback = stringResource(R.string.kaariger_order_fallback)
                if (line.productName.isNotBlank() && line.productName != orderFallback) {
                    Text(
                        line.productName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val budgetNote = if (line.unpaidCarry > 0.0) {
                    "${formatIndianRupee(line.weekKharcha)} (+${formatIndianRupee(line.unpaidCarry)} carry)"
                } else {
                    formatIndianRupee(line.weekKharcha)
                }
                Text(
                    stringResource(
                        R.string.kaariger_hisaab_week_paid_left_detailed,
                        budgetNote,
                        formatIndianRupee(line.paid),
                        formatIndianRupee(line.kharchaRemaining)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    stringResource(R.string.kaariger_hisaab_order_baaki),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    formatIndianRupee(line.kharchaRemaining),
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium,
                    color = Amber
                )
            }
        }
    }
}

@Composable
private fun HisaabRow(
    label: String,
    value: String,
    valueColor: Color = Color.Unspecified,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = if (bold) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text(
            value,
            style = if (bold) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}
