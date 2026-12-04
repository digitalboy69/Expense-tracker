@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.spendflow.app

import android.content.Context
import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

// ==========================================================
// V4.0 MODELS, PRIVACY & JSON BACKUP
// ==========================================================
enum class PayMode(val label: String, val icon: ImageVector, val color: Color) {
    UPI("UPI", Icons.Rounded.QrCode2, AccentPurple),
    CASH("Cash", Icons.Rounded.Payments, IncomeNeon),
    CARD("Card", Icons.Rounded.CreditCard, Sky)
}

val LocalPrivacy = compositionLocalOf { false }

fun fmtAmt(a: Double, hide: Boolean): String = if (hide) "₹••••" else formatAmount(a)

fun fmtSignedAmt(a: Double, hide: Boolean, forcePlus: Boolean = false): String {
    if (hide) return (if (a < 0) "-" else if (forcePlus && a > 0) "+" else "") + "₹••••"
    return (if (forcePlus && a > 0) "+" else "") + formatAmount(a)
}

data class ParsedBackup(
    val categories: List<Category>,
    val transactions: List<ExpenseTx>,
    val debts: List<Debt>,
    val budget: Double,
    val exportedAt: Long
)

fun defaultBackupFilename(): String =
    "ExpenseTrackerPro_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".json"

fun buildFullBackupJson(
    categories: List<Category>,
    transactions: List<ExpenseTx>,
    debts: List<Debt>,
    budget: Double
): String {
    val catsArr = JSONArray()
    for (c in categories) {
        catsArr.put(
            JSONObject()
                .put("id", c.id)
                .put("name", c.name)
                .put("iconKey", c.iconKey)
                .put("color", c.color)
        )
    }
    val txsArr = JSONArray()
    for (t in transactions) {
        val o = JSONObject()
            .put("id", t.id)
            .put("title", t.title)
            .put("amount", t.amount)
            .put("type", t.type.name)
            .put("categoryId", t.categoryId)
            .put("timestamp", t.timestamp)
        if (t.payMode != null) o.put("payMode", t.payMode.name)
        txsArr.put(o)
    }
    val debtsArr = JSONArray()
    for (d in debts) {
        val pa = JSONArray()
        for (p in d.payments) pa.put(JSONObject().put("amount", p.amount).put("timestamp", p.timestamp))
        debtsArr.put(
            JSONObject()
                .put("id", d.id)
                .put("shop", d.shop)
                .put("amount", d.amount)
                .put("reason", d.reason)
                .put("timestamp", d.timestamp)
                .put("dueTs", d.dueTs)
                .put("payments", pa)
        )
    }
    return JSONObject()
        .put("app", "Expense Tracker Pro")
        .put("schemaVersion", 4)
        .put("exportedAt", System.currentTimeMillis())
        .put("budget", budget)
        .put("categories", catsArr)
        .put("transactions", txsArr)
        .put("debts", debtsArr)
        .toString(2)
}

fun parseFullBackupJson(raw: String): Result<ParsedBackup> = runCatching {
    val root = JSONObject(raw.trim())
    val hasValidKey = root.has("transactions") || root.has("txs") || root.has("categories") || root.has("debts")
    require(hasValidKey) { "Not a valid Expense Tracker Pro backup file" }

    val catsArr = root.optJSONArray("categories") ?: JSONArray()
    val cats = (0 until catsArr.length()).mapNotNull { i ->
        runCatching {
            val o = catsArr.getJSONObject(i)
            Category(o.getString("id"), o.getString("name"), o.getString("iconKey"), o.getLong("color"))
        }.getOrNull()
    }

    val txsArr = root.optJSONArray("transactions") ?: root.optJSONArray("txs") ?: JSONArray()
    val txs = (0 until txsArr.length()).mapNotNull { i ->
        runCatching {
            val o = txsArr.getJSONObject(i)
            val pm = o.optString("payMode", "").takeIf { it.isNotEmpty() }
                ?.let { n -> PayMode.entries.firstOrNull { it.name == n } }
            ExpenseTx(
                o.getString("id"), o.getString("title"), o.getDouble("amount"),
                TxType.valueOf(o.getString("type")), o.getString("categoryId"),
                o.getLong("timestamp"), pm
            )
        }.getOrNull()
    }

    val debtsArr = root.optJSONArray("debts") ?: JSONArray()
    val debts = (0 until debtsArr.length()).mapNotNull { i ->
        runCatching {
            val o = debtsArr.getJSONObject(i)
            val pa = o.optJSONArray("payments") ?: JSONArray()
            Debt(
                o.getString("id"), o.getString("shop"), o.getDouble("amount"), o.optString("reason", ""),
                o.getLong("timestamp"), o.optLong("dueTs", 0L),
                (0 until pa.length()).map { j ->
                    val x = pa.getJSONObject(j)
                    DebtPayment(x.getDouble("amount"), x.getLong("timestamp"))
                }
            )
        }.getOrNull()
    }

    val budget = root.optDouble("budget", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
    val exportedAt = root.optLong("exportedAt", 0L)
    ParsedBackup(cats, txs, debts, budget, exportedAt)
}

fun shareJsonBackup(context: Context, json: String) {
    val i = Intent(Intent.ACTION_SEND)
    i.type = "application/json"
    i.putExtra(Intent.EXTRA_SUBJECT, "Expense Tracker Pro Backup")
    i.putExtra(Intent.EXTRA_TEXT, json)
    context.startActivity(Intent.createChooser(i, "Share JSON backup"))
}

// ==========================================================
// PAYMENT TAGS & HOME SEARCH / FILTER BAR
// ==========================================================
@Composable
fun PayModeBadge(mode: PayMode) {
    Row(
        Modifier.clip(RoundedCornerShape(7.dp))
            .background(mode.color.copy(0.16f))
            .border(0.75.dp, mode.color.copy(0.32f), RoundedCornerShape(7.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(mode.icon, null, tint = mode.color, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(3.dp))
        Text(mode.label, color = mode.color, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun PayModeRow(selected: PayMode, onSelect: (PayMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Payment method", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PayMode.entries.forEach { m ->
                val sel = m == selected
                val bg by animateColorAsState(if (sel) m.color.copy(0.24f) else SurfaceElevated, label = "pmBg")
                val borderCol by animateColorAsState(if (sel) m.color else BorderSubtle, label = "pmBr")
                Row(
                    Modifier.weight(1f).pressable { onSelect(m) }
                        .clip(RoundedCornerShape(14.dp)).background(bg)
                        .border(1.dp, borderCol, RoundedCornerShape(14.dp))
                        .padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(m.icon, null, tint = if (sel) m.color else TextMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(m.label, color = if (sel) TextPrimary else TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun SearchFilterBar(
    query: String,
    onQuery: (String) -> Unit,
    typeFilter: TxType?,
    onType: (TxType?) -> Unit,
    payFilter: PayMode?,
    onPay: (PayMode?) -> Unit,
    catFilter: String?,
    onCat: (String?) -> Unit,
    categories: List<Category>,
    onClearAll: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val activeCount = (if (typeFilter != null) 1 else 0) + (if (payFilter != null) 1 else 0) + (if (catFilter != null) 1 else 0)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { if (it.length <= 50) onQuery(it) },
                placeholder = { Text("Search notes, category, UPI...", color = TextMuted, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextMuted, modifier = Modifier.size(19.dp)) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQuery("") }) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                } else null,
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                    focusedBorderColor = AccentNeon, unfocusedBorderColor = Color.White.copy(0.10f),
                    focusedContainerColor = SurfaceDark, unfocusedContainerColor = SurfaceDark,
                    cursorColor = AccentNeon
                )
            )
            Box {
                Box(
                    Modifier.size(52.dp).pressable { expanded = !expanded }
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (expanded || activeCount > 0) AccentNeon.copy(0.24f) else SurfaceDark)
                        .glassBorder(RoundedCornerShape(18.dp), if (expanded || activeCount > 0) 0.35f else 0.14f),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Tune, "Filters",
                        tint = if (expanded || activeCount > 0) Color.White else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (activeCount > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp)
                            .size(18.dp).clip(CircleShape).background(AccentNeon),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(activeCount.toString(), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(200)) + expandVertically(tween(240)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(200))
        ) {
            GlassCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Filter activity", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (activeCount > 0 || query.isNotEmpty()) {
                        Text(
                            "Reset",
                            color = AccentNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.pressable(onClearAll).padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // Type chips
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterMiniChip("All", typeFilter == null, AccentNeon) { onType(null) }
                    FilterMiniChip("Expense", typeFilter == TxType.EXPENSE, ExpenseNeon) {
                        onType(if (typeFilter == TxType.EXPENSE) null else TxType.EXPENSE)
                    }
                    FilterMiniChip("Income", typeFilter == TxType.INCOME, IncomeNeon) {
                        onType(if (typeFilter == TxType.INCOME) null else TxType.INCOME)
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Payment method chips
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterMiniChip("Any Pay", payFilter == null, AccentNeon) { onPay(null) }
                    PayMode.entries.forEach { m ->
                        FilterMiniChip(m.label, payFilter == m, m.color) {
                            onPay(if (payFilter == m) null else m)
                        }
                    }
                }

                if (categories.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "cat_all") {
                            FilterMiniChip("All Categories", catFilter == null, AccentNeon) { onCat(null) }
                        }
                        items(categories, key = { it.id }) { c ->
                            FilterMiniChip(c.name, catFilter == c.id, decodeColor(c.color)) {
                                onCat(if (catFilter == c.id) null else c.id)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterMiniChip(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) color.copy(0.25f) else SurfaceElevated, label = "fmcBg")
    val br by animateColorAsState(if (selected) color else BorderSubtle, label = "fmcBr")
    Box(
        Modifier.pressable(onClick)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .border(1.dp, br, RoundedCornerShape(11.dp))
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            color = if (selected) Color.White else TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

// ==========================================================
// 4-TAB FLOATING DOCK
// ==========================================================
@Composable
fun FloatingNav4(
    selected: Int,
    pendingDebts: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val t = rememberInfiniteTransition(label = "pulse4")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p4")
    val fabStart by animateColorAsState(if (selected == 2) Amber else AccentNeon, tween(300), label = "fabS")
    val fabEnd by animateColorAsState(if (selected == 2) ExpenseNeon else AccentPurple, tween(300), label = "fabE")

    Box(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(34.dp))
                .background(Color(0xF0121216)).glassBorder(RoundedCornerShape(34.dp), 0.18f)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                DockTab(0, selected, Icons.Rounded.Home, "Home", 0, onSelect, Modifier.weight(1f))
                DockTab(1, selected, Icons.Rounded.PieChart, "Insights", 0, onSelect, Modifier.weight(1f))
            }
            Spacer(Modifier.width(68.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                DockTab(2, selected, Icons.Rounded.Storefront, "Udhaar", pendingDebts, onSelect, Modifier.weight(1f))
                DockTab(3, selected, Icons.Rounded.Widgets, "Vault", 0, onSelect, Modifier.weight(1f))
            }
        }

        Box(
            Modifier.offset(y = (-20).dp).size(58.dp)
                .drawBehind {
                    val r = size.minDimension * (0.86f + 0.2f * p)
                    drawCircle(Brush.radialGradient(listOf(fabStart.copy(0.35f + 0.2f * p), Color.Transparent)), radius = r)
                }
                .pressable(onClick = onAdd)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(fabStart, fabEnd)))
                .border(1.dp, Color.White.copy(0.28f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Add,
                if (selected == 2) "Add debt" else "Add record",
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun DockTab(
    id: Int,
    selected: Int,
    icon: ImageVector,
    label: String,
    badge: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sel = id == selected
    val tint by animateColorAsState(if (sel) Color.White else TextMuted, label = "dtTint")
    val pill by animateColorAsState(if (sel) AccentNeon.copy(0.22f) else Color.Transparent, label = "dtPill")
    val scale by animateFloatAsState(if (sel) 1.12f else 1f, spring(dampingRatio = 0.45f, stiffness = 420f), label = "dtScale")

    Column(
        modifier.pressable { onSelect(id) }
            .padding(horizontal = 2.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(pill)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box {
            Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp).graphicsLayer { scaleX = scale; scaleY = scale })
            if (badge > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp)
                        .size(15.dp).clip(CircleShape).background(ExpenseNeon),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (badge > 9) "9+" else badge.toString(), color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

// ==========================================================
// VAULT SCREEN (BACKUP/RESTORE, PRIVACY, CATEGORY EDITOR)
// ==========================================================
@Composable
fun VaultScreen(
    txCount: Int,
    debtCount: Int,
    categories: List<Category>,
    txs: List<ExpenseTx>,
    budget: Double,
    privacyMode: Boolean,
    state: LazyListState,
    onTogglePrivacy: (Boolean) -> Unit,
    onSaveJsonFile: () -> Unit,
    onRestoreJsonFile: () -> Unit,
    onShareJson: () -> Unit,
    onExportCsv: () -> Unit,
    onEditBudget: () -> Unit,
    onAddCategory: () -> Unit,
    onEditCategory: (Category) -> Unit,
    onOpenGuide: () -> Unit
) {
    val hide = LocalPrivacy.current
    val catCounts = remember(txs) { txs.groupingBy { it.categoryId }.eachCount() }

    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "vault_hero") {
            val shape = RoundedCornerShape(30.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape)
                    .background(Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF2E1065), Color(0xFF111114))))
                    .glassBorder(shape, 0.22f)
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(AccentNeon, AccentPurple))),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Shield, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Vault & Backup", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black)
                        Text("100% offline • saved locally on device", color = TextMuted, fontSize = 12.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VaultStatChip(Modifier.weight(1f), txCount.toString(), "Records", AccentNeon)
                    VaultStatChip(Modifier.weight(1f), categories.size.toString(), "Categories", AccentPurple)
                    VaultStatChip(Modifier.weight(1f), debtCount.toString(), "Udhaar", Amber)
                }
            }
        }

        // Privacy Mode card
        item(key = "vault_privacy") {
            GlassCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                                .background((if (privacyMode) AccentNeon else TextMuted).copy(0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (privacyMode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                null,
                                tint = if (privacyMode) AccentNeon else TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Privacy mode", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                if (privacyMode) "All ₹ amounts are masked as ₹••••" else "Hide balances & amounts on screen",
                                color = TextMuted, fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = privacyMode,
                        onCheckedChange = onTogglePrivacy,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AccentNeon,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceElevated
                        )
                    )
                }
            }
        }

        // JSON Backup & Restore card
        item(key = "vault_backup") {
            GlassCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                Text("JSON Backup & Restore", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Save a complete .json snapshot of all records, categories, budget & Udhaar, or restore from any saved file.",
                    color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.weight(1f).pressable(onSaveJsonFile)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Brush.horizontalGradient(listOf(AccentNeon, AccentPurple)))
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save .json", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        Modifier.weight(1f).pressable(onRestoreJsonFile)
                            .clip(RoundedCornerShape(15.dp))
                            .background(IncomeNeon.copy(0.18f))
                            .border(1.dp, IncomeNeon.copy(0.4f), RoundedCornerShape(15.dp))
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Upload, null, tint = IncomeNeon, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore .json", color = IncomeNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VaultSmallAction(Modifier.weight(1f), Icons.Rounded.Share, "Share JSON", Sky, onShareJson)
                    VaultSmallAction(Modifier.weight(1f), Icons.Rounded.ReceiptLong, "Export CSV", Amber, onExportCsv)
                }
            }
        }

        // Quick Budget + Guide
        item(key = "vault_quick") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCard(Modifier.weight(1f).pressable(onEditBudget), padding = 14.dp) {
                    Icon(Icons.Rounded.Savings, null, tint = IncomeNeon, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Monthly limit", color = TextMuted, fontSize = 11.sp)
                    Text(
                        if (budget > 0.0) fmtAmt(budget, hide) else "Not set",
                        color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1
                    )
                }
                GlassCard(Modifier.weight(1f).pressable(onOpenGuide), padding = 14.dp) {
                    Icon(Icons.Rounded.Info, null, tint = AccentNeon, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Help & tips", color = TextMuted, fontSize = 11.sp)
                    Text("App guide", color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 15.sp)
                }
            }
        }

        // Category Editor header
        item(key = "vault_cats_head") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Category editor", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("Tap any category to edit or delete", color = TextMuted, fontSize = 11.sp)
                }
                Row(
                    Modifier.pressable(onAddCategory)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentNeon.copy(0.2f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Add, null, tint = AccentNeon, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New", color = AccentNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        items(categories, key = { "vc_" + it.id }) { cat ->
            val tint = decodeColor(cat.color)
            val count = catCounts[cat.id] ?: 0
            val shape = RoundedCornerShape(20.dp)
            Row(
                Modifier.fillMaxWidth().pressable { onEditCategory(cat) }
                    .clip(shape)
                    .background(Brush.horizontalGradient(listOf(tint.copy(0.12f), SurfaceDark, SurfaceDark)))
                    .glassBorder(shape, 0.10f)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(tint.copy(0.34f), tint.copy(0.12f)))),
                    contentAlignment = Alignment.Center
                ) { Icon(CategoryIcons[cat.iconKey] ?: Icons.Rounded.Category, null, tint = tint, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(cat.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(count.toString() + (if (count == 1) " record" else " records"), color = TextMuted, fontSize = 11.sp)
                }
                Icon(Icons.Rounded.Edit, "Edit", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun VaultStatChip(modifier: Modifier, value: String, label: String, color: Color) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(0.06f)).padding(vertical = 10.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = color, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Text(label, color = TextMuted, fontSize = 11.sp)
    }
}

@Composable
private fun VaultSmallAction(modifier: Modifier, icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        modifier.pressable(onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

// ==========================================================
// CATEGORY EDITOR SHEET & RESTORE CONFIRMATION DIALOG
// ==========================================================
@Composable
fun EditCategorySheet(
    editing: Category?,
    canDelete: Boolean,
    usageCount: Int,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit,
    onDelete: (Category) -> Unit
) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var iconKey by remember { mutableStateOf(editing?.iconKey ?: CategoryIcons.keys.first()) }
    var color by remember { mutableStateOf(editing?.let { decodeColor(it.color) } ?: CategoryColors[0]) }
    var attempted by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = SurfaceElevated, scrimColor = Color.Black.copy(0.6f)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (editing == null) "Create category" else "Edit category", fontSize = 20.sp, fontWeight = FontWeight.Black, color = TextPrimary)
                if (editing != null && canDelete) {
                    Box(
                        Modifier.pressable { confirmDelete = true }.clip(RoundedCornerShape(12.dp))
                            .background(ExpenseNeon.copy(0.15f)).padding(12.dp, 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Delete, null, tint = ExpenseNeon, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = ExpenseNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = name, onValueChange = { if (it.length <= 20) name = it },
                label = { Text("Name") }, singleLine = true, isError = attempted && name.isBlank(),
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = fieldColors()
            )

            Text("Color", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(CategoryColors) { c ->
                    Box(
                        Modifier.size(40.dp).pressable { color = c }.clip(CircleShape).background(c)
                            .border(if (c == color) 3.dp else 0.dp, Color.White, CircleShape)
                    )
                }
            }

            Text("Icon", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(CategoryIcons.keys.toList()) { k ->
                    val isSel = k == iconKey
                    Box(
                        Modifier.size(48.dp).pressable { iconKey = k }.clip(RoundedCornerShape(14.dp))
                            .background(if (isSel) color else SurfaceDark),
                        contentAlignment = Alignment.Center
                    ) { Icon(CategoryIcons[k]!!, null, tint = if (isSel) Color.White else TextMuted) }
                }
            }

            Box(
                Modifier.fillMaxWidth().height(56.dp)
                    .pressable {
                        if (name.isBlank()) attempted = true
                        else {
                            onSave(
                                Category(
                                    id = editing?.id ?: UUID.randomUUID().toString(),
                                    name = name.trim(),
                                    iconKey = iconKey,
                                    color = color.encode()
                                )
                            )
                            close()
                        }
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(AccentNeon, AccentPurple))),
                contentAlignment = Alignment.Center
            ) { Text(if (editing == null) "Create" else "Save changes", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }

    if (confirmDelete && editing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete " + editing.name + "?", color = TextPrimary, fontWeight = FontWeight.Black) },
            text = {
                Text(
                    if (usageCount > 0) usageCount.toString() + " existing records will be safely moved to another category."
                    else "This category has no records and will be removed.",
                    color = TextMuted, fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete(editing); close() }) {
                    Text("Delete", color = ExpenseNeon, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = TextMuted) }
            }
        )
    }
}

@Composable
fun RestoreConfirmDialog(
    backup: ParsedBackup,
    onDismiss: () -> Unit,
    onMerge: () -> Unit,
    onReplace: () -> Unit
) {
    val exportedText = remember(backup.exportedAt) {
        if (backup.exportedAt > 0L) SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(backup.exportedAt))
        else "Unknown date"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Restore JSON backup", color = TextPrimary, fontWeight = FontWeight.Black) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backup date: " + exportedText, color = TextMuted, fontSize = 12.sp)
                Text(
                    backup.transactions.size.toString() + " records • " +
                        backup.categories.size.toString() + " categories • " +
                        backup.debts.size.toString() + " debts",
                    color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    "Merge keeps your current data and adds missing items. Replace overwrites current data with this backup.",
                    color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onReplace) { Text("Replace", color = ExpenseNeon, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onMerge) { Text("Merge", color = IncomeNeon, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
        }
    )
}
