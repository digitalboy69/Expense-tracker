@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.spendflow.app

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormatSymbols
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.roundToInt

// ==========================================================
// 1. THEME
// ==========================================================
val BgOLED = Color(0xFF030303)
val SurfaceDark = Color(0xFF111114)
val SurfaceElevated = Color(0xFF1B1B20)
val BorderSubtle = Color.White.copy(alpha = 0.08f)
val TextPrimary = Color(0xFFF8FAFC)
val TextMuted = Color(0xFF8B929D)
val AccentNeon = Color(0xFF6366F1)
val AccentPurple = Color(0xFFA855F7)
val IncomeNeon = Color(0xFF10B981)
val ExpenseNeon = Color(0xFFF43F5E)
val Amber = Color(0xFFF59E0B)
val Sky = Color(0xFF38BDF8)

val CategoryColors = listOf(
    Color(0xFFF43F5E), Color(0xFFF97316), Color(0xFFEAB308), Color(0xFF10B981),
    Color(0xFF06B6D4), Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFD946EF)
)
val CategoryIcons = mapOf(
    "Food" to Icons.Rounded.Restaurant, "Transport" to Icons.Rounded.DirectionsCar,
    "Shopping" to Icons.Rounded.ShoppingBag, "Bills" to Icons.Rounded.ReceiptLong,
    "Health" to Icons.Rounded.Favorite, "Fun" to Icons.Rounded.Movie,
    "Home" to Icons.Rounded.Home, "Salary" to Icons.Rounded.AccountBalanceWallet,
    "Gift" to Icons.Rounded.CardGiftcard, "Star" to Icons.Rounded.Star
)

private val AppColors = darkColorScheme(
    primary = AccentNeon, onPrimary = Color.White,
    background = BgOLED, onBackground = TextPrimary,
    surface = SurfaceDark, onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated, onSurfaceVariant = TextMuted,
    primaryContainer = Color(0xFF312E81), onPrimaryContainer = Color.White,
    secondaryContainer = SurfaceElevated, onSecondaryContainer = TextPrimary,
    tertiaryContainer = Color(0xFF3B0764), onTertiaryContainer = Color.White,
    surfaceContainerHigh = SurfaceElevated, surfaceContainerHighest = Color(0xFF26262E),
    outline = Color(0xFF3A3A44), outlineVariant = Color(0xFF2A2A32)
)

// Stored as plain ARGB. Old saved data (packed Compose value) is migrated on read.
fun Color.encode(): Long = toArgb().toLong() and 0xFFFFFFFFL
fun decodeColor(v: Long): Color {
    val hi = v ushr 32
    return Color(if (hi != 0L) hi.toInt() else v.toInt())
}

// ==========================================================
// 2. MODELS
// ==========================================================
enum class TxType { EXPENSE, INCOME }
enum class TimeFilter(val label: String) {
    TODAY("Today"), WEEK("This Week"), MONTH("This Month"), YEAR("This Year"), ALL("All Time")
}

data class Category(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val iconKey: String,
    val color: Long
)

data class ExpenseTx(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amount: Double,
    val type: TxType,
    val categoryId: String,
    val timestamp: Long = System.currentTimeMillis(),
    val payMode: PayMode? = null
)

data class DebtPayment(val amount: Double, val timestamp: Long)

data class Debt(
    val id: String = UUID.randomUUID().toString(),
    val shop: String,
    val amount: Double,
    val reason: String,
    val timestamp: Long = System.currentTimeMillis(),
    val dueTs: Long = 0L,
    val payments: List<DebtPayment> = emptyList()
) {
    val paid: Double get() = payments.sumOf { it.amount }
    val remaining: Double get() = (amount - paid).coerceAtLeast(0.0)
    val settled: Boolean get() = remaining <= 0.005
}

sealed interface ListEntry { val key: String }
data class DayHeader(val label: String, val net: Double, override val key: String) : ListEntry
data class TxEntry(val tx: ExpenseTx) : ListEntry { override val key: String get() = tx.id }

class CatSlice(val id: String, val cat: Category?, val amount: Double, val count: Int)
class Bucket(val label: String, val amount: Double)
class Heat(val amounts: DoubleArray, val max: Double, val todayIndex: Int)
class Tile(val icon: ImageVector, val label: String, val value: String, val sub: String, val color: Color)
class Insights(
    val total: Double, val income: Double, val prevTotal: Double?, val slices: List<CatSlice>,
    val avgPerDay: Double, val projection: Double?, val activeDays: Int, val busiestDay: String,
    val wdLabels: List<String>, val wdValues: List<Double>, val wdBest: Int,
    val biggest: ExpenseTx?, val avgTx: Double, val count: Int
)

// ==========================================================
// 3. VIEWMODEL (serialized, race-free persistence)
// ==========================================================
class SpendViewModel : ViewModel() {
    private var prefs: SharedPreferences? = null
    private val lock = Mutex()
    private val ready = MutableStateFlow(false)

    private val _transactions = MutableStateFlow<List<ExpenseTx>>(emptyList())
    val transactions: StateFlow<List<ExpenseTx>> = _transactions.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    private val _budget = MutableStateFlow(0.0)
    val budget: StateFlow<Double> = _budget.asStateFlow()

    private val _debts = MutableStateFlow<List<Debt>>(emptyList())
    val debts: StateFlow<List<Debt>> = _debts.asStateFlow()

    private val _guideSeen = MutableStateFlow<Boolean?>(null)
    val guideSeen: StateFlow<Boolean?> = _guideSeen.asStateFlow()

    private val _privacyMode = MutableStateFlow(false)
    val privacyMode: StateFlow<Boolean> = _privacyMode.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("spendflow_v2_db", Context.MODE_PRIVATE)
        prefs = p
        viewModelScope.launch(Dispatchers.IO) {
            val cats = runCatching { readCategories(p) }.getOrElse { defaultCategories() }
            val txs = runCatching { readTransactions(p) }.getOrElse { emptyList() }
            _categories.update { cur -> (cats + cur).distinctBy { it.id } }
            _transactions.update { cur -> (cur + txs).distinctBy { it.id }.sortedByDescending { it.timestamp } }
            _budget.value = p.getString("budget", null)?.toDoubleOrNull() ?: 0.0
            val loadedDebts = runCatching { readDebts(p) }.getOrElse { emptyList() }
            _debts.update { cur -> (cur + loadedDebts).distinctBy { it.id }.sortedByDescending { it.timestamp } }
            _guideSeen.value = p.getBoolean("guide_seen", false)
            _privacyMode.value = p.getBoolean("privacy_mode", false)
            ready.value = true
            if (p.getString("categories", null) == null) persistCategories()
        }
    }

    private fun defaultCategories() = listOf(
        Category(name = "Food", iconKey = "Food", color = CategoryColors[1].encode()),
        Category(name = "Transport", iconKey = "Transport", color = CategoryColors[4].encode()),
        Category(name = "Shopping", iconKey = "Shopping", color = CategoryColors[7].encode()),
        Category(name = "Bills", iconKey = "Bills", color = CategoryColors[2].encode()),
        Category(name = "Health", iconKey = "Health", color = CategoryColors[0].encode()),
        Category(name = "Salary", iconKey = "Salary", color = CategoryColors[3].encode())
    )

    private fun readCategories(p: SharedPreferences): List<Category> {
        val raw = p.getString("categories", null) ?: return defaultCategories()
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Category(o.getString("id"), o.getString("name"), o.getString("iconKey"), o.getLong("color"))
        }
    }

    private fun readTransactions(p: SharedPreferences): List<ExpenseTx> {
        val raw = p.getString("txs", null) ?: return emptyList()
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                val pm = o.optString("payMode", "").takeIf { it.isNotEmpty() }
                    ?.let { n -> PayMode.entries.firstOrNull { it.name == n } }
                ExpenseTx(
                    o.getString("id"), o.getString("title"), o.getDouble("amount"),
                    TxType.valueOf(o.getString("type")), o.getString("categoryId"),
                    o.getLong("timestamp"), pm
                )
            }.getOrNull()
        }
    }

    private fun persistTx() {
        val p = prefs ?: return
        viewModelScope.launch(Dispatchers.IO) {
            ready.first { it }
            lock.withLock {
                val arr = JSONArray()
                for (t in _transactions.value) {
                    val obj = JSONObject().put("id", t.id).put("title", t.title).put("amount", t.amount)
                        .put("type", t.type.name).put("categoryId", t.categoryId).put("timestamp", t.timestamp)
                    if (t.payMode != null) obj.put("payMode", t.payMode.name)
                    arr.put(obj)
                }
                p.edit().putString("txs", arr.toString()).apply()
            }
        }
    }

    private fun persistCategories() {
        val p = prefs ?: return
        viewModelScope.launch(Dispatchers.IO) {
            ready.first { it }
            lock.withLock {
                val arr = JSONArray()
                for (c in _categories.value) {
                    arr.put(JSONObject().put("id", c.id).put("name", c.name).put("iconKey", c.iconKey).put("color", c.color))
                }
                p.edit().putString("categories", arr.toString()).apply()
            }
        }
    }

    fun upsertTransaction(tx: ExpenseTx) {
        _transactions.update { cur -> (cur.filterNot { it.id == tx.id } + tx).sortedByDescending { it.timestamp } }
        persistTx()
    }

    fun deleteTransaction(id: String) {
        _transactions.update { cur -> cur.filterNot { it.id == id } }
        persistTx()
    }

    private fun readDebts(p: SharedPreferences): List<Debt> {
        val raw = p.getString("debts", null) ?: return emptyList()
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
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
    }

    private fun persistDebts() {
        val p = prefs ?: return
        viewModelScope.launch(Dispatchers.IO) {
            ready.first { it }
            lock.withLock {
                val arr = JSONArray()
                for (d in _debts.value) {
                    val pa = JSONArray()
                    for (x in d.payments) pa.put(JSONObject().put("amount", x.amount).put("timestamp", x.timestamp))
                    arr.put(
                        JSONObject().put("id", d.id).put("shop", d.shop).put("amount", d.amount)
                            .put("reason", d.reason).put("timestamp", d.timestamp).put("dueTs", d.dueTs).put("payments", pa)
                    )
                }
                p.edit().putString("debts", arr.toString()).apply()
            }
        }
    }

    fun upsertDebt(d: Debt) {
        _debts.update { cur -> (cur.filterNot { it.id == d.id } + d).sortedByDescending { it.timestamp } }
        persistDebts()
    }

    fun deleteDebt(id: String) {
        _debts.update { cur -> cur.filterNot { it.id == id } }
        persistDebts()
    }

    fun addCategory(cat: Category) {
        _categories.update { it + cat }
        persistCategories()
    }

    fun updateCategory(cat: Category) {
        _categories.update { list -> list.map { if (it.id == cat.id) cat else it } }
        persistCategories()
    }

    fun deleteCategory(id: String): Boolean {
        val cur = _categories.value
        if (cur.size <= 1) return false
        val fallback = cur.first { it.id != id }
        val touched = _transactions.value.any { it.categoryId == id }
        if (touched) {
            _transactions.update { list -> list.map { if (it.categoryId == id) it.copy(categoryId = fallback.id) else it } }
            persistTx()
        }
        _categories.update { it.filterNot { c -> c.id == id } }
        persistCategories()
        return true
    }

    fun setBudget(v: Double) {
        _budget.value = v
        prefs?.edit()?.putString("budget", v.toString())?.apply()
    }

    fun markGuideSeen() {
        _guideSeen.value = true
        prefs?.edit()?.putBoolean("guide_seen", true)?.apply()
    }

    fun setPrivacyMode(enabled: Boolean) {
        _privacyMode.value = enabled
        prefs?.edit()?.putBoolean("privacy_mode", enabled)?.apply()
    }

    fun exportBackupJson(): String =
        buildFullBackupJson(_categories.value, _transactions.value, _debts.value, _budget.value)

    fun applyRestore(backup: ParsedBackup, replace: Boolean) {
        if (replace) {
            _categories.value = backup.categories.ifEmpty { defaultCategories() }
            _transactions.value = backup.transactions.sortedByDescending { it.timestamp }
            _debts.value = backup.debts.sortedByDescending { it.timestamp }
            setBudget(backup.budget)
        } else {
            _categories.update { cur -> (cur + backup.categories).distinctBy { it.id } }
            _transactions.update { cur -> (cur + backup.transactions).distinctBy { it.id }.sortedByDescending { it.timestamp } }
            _debts.update { cur -> (cur + backup.debts).distinctBy { it.id }.sortedByDescending { it.timestamp } }
            if (_budget.value <= 0.0 && backup.budget > 0.0) setBudget(backup.budget)
        }
        persistCategories()
        persistTx()
        persistDebts()
    }
}

// ==========================================================
// 4. UTILITIES
// ==========================================================
const val DAY_MS = 86_400_000L
private val inFormat: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 }
private val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
private val dayFmt = SimpleDateFormat("EEE, dd MMM", Locale.getDefault())
private val dayYearFmt = SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault())
private val dateTimeFmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
private val monthFmt = SimpleDateFormat("MMM", Locale.getDefault())
private val amountRegex = Regex("\\d{0,9}(\\.\\d{0,2})?")

fun formatAmount(a: Double): String {
    val r = Math.round(a * 100.0) / 100.0
    inFormat.minimumFractionDigits = if (r % 1.0 == 0.0) 0 else 2
    return (if (r < 0) "-₹" else "₹") + inFormat.format(abs(r))
}
fun formatTime(ts: Long): String = timeFmt.format(Date(ts))
fun trimAmount(a: Double): String = if (a % 1.0 == 0.0) a.toLong().toString() else String.format(Locale.US, "%.2f", a)

private fun midnight(c: Calendar): Calendar {
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c
}

fun dayStart(ts: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = ts
    return midnight(c).timeInMillis
}

private fun unitOf(f: TimeFilter): Pair<Int, Int> = when (f) {
    TimeFilter.TODAY -> Pair(Calendar.DAY_OF_MONTH, 1)
    TimeFilter.WEEK -> Pair(Calendar.DAY_OF_MONTH, 7)
    TimeFilter.MONTH -> Pair(Calendar.MONTH, 1)
    TimeFilter.YEAR -> Pair(Calendar.YEAR, 1)
    TimeFilter.ALL -> Pair(Calendar.DAY_OF_MONTH, 0)
}

fun periodStart(f: TimeFilter, offset: Int = 0): Long {
    if (f == TimeFilter.ALL) return 0L
    val c = midnight(Calendar.getInstance())
    when (f) {
        TimeFilter.WEEK -> c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek)
        TimeFilter.MONTH -> c.set(Calendar.DAY_OF_MONTH, 1)
        TimeFilter.YEAR -> c.set(Calendar.DAY_OF_YEAR, 1)
        else -> {}
    }
    if (offset != 0) {
        val (fld, amt) = unitOf(f)
        c.add(fld, amt * offset)
    }
    return c.timeInMillis
}

fun periodEnd(f: TimeFilter, start: Long): Long {
    if (f == TimeFilter.ALL) return Long.MAX_VALUE
    val c = Calendar.getInstance()
    c.timeInMillis = start
    val (fld, amt) = unitOf(f)
    c.add(fld, amt)
    return c.timeInMillis
}

fun dayLabel(d: Long, today: Long): String {
    if (d == today) return "Today"
    val c = Calendar.getInstance()
    c.timeInMillis = today
    c.add(Calendar.DAY_OF_MONTH, -1)
    if (d == c.timeInMillis) return "Yesterday"
    val yNow = Calendar.getInstance().get(Calendar.YEAR)
    c.timeInMillis = d
    return (if (c.get(Calendar.YEAR) == yNow) dayFmt else dayYearFmt).format(Date(d))
}

fun localToUtcDay(ts: Long): Long {
    val l = Calendar.getInstance()
    l.timeInMillis = ts
    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    u.clear()
    u.set(l.get(Calendar.YEAR), l.get(Calendar.MONTH), l.get(Calendar.DAY_OF_MONTH))
    return u.timeInMillis
}

fun mergeDate(ts: Long, utcDay: Long): Long {
    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    u.timeInMillis = utcDay
    val l = Calendar.getInstance()
    l.timeInMillis = ts
    l.set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
    return l.timeInMillis
}

fun buildEntries(txs: List<ExpenseTx>): List<ListEntry> {
    if (txs.isEmpty()) return emptyList()
    val today = dayStart(System.currentTimeMillis())
    val out = ArrayList<ListEntry>(txs.size + 8)
    txs.groupBy { dayStart(it.timestamp) }.forEach { (d, list) ->
        val net = list.sumOf { if (it.type == TxType.INCOME) it.amount else -it.amount }
        out.add(DayHeader(dayLabel(d, today), net, "h" + d))
        list.forEach { out.add(TxEntry(it)) }
    }
    return out
}

fun computeInsights(filter: TimeFilter, txs: List<ExpenseTx>, all: List<ExpenseTx>, catMap: Map<String, Category>): Insights {
    val ex = txs.filter { it.type == TxType.EXPENSE }
    val total = ex.sumOf { it.amount }
    val income = txs.filter { it.type == TxType.INCOME }.sumOf { it.amount }
    val slices = ex.groupBy { it.categoryId }
        .map { (id, l) -> CatSlice(id, catMap[id], l.sumOf { it.amount }, l.size) }
        .sortedByDescending { it.amount }
    val now = System.currentTimeMillis()
    val firstTs = if (filter == TimeFilter.ALL) (txs.minOfOrNull { it.timestamp } ?: now) else periodStart(filter)
    val elapsed = maxOf(1, ((now - dayStart(firstTs)) / DAY_MS).toInt() + 1)
    val avg = total / elapsed
    val projection: Double? = when (filter) {
        TimeFilter.WEEK -> avg * 7
        TimeFilter.MONTH -> avg * Calendar.getInstance().getActualMaximum(Calendar.DAY_OF_MONTH)
        TimeFilter.YEAR -> avg * 365
        else -> null
    }
    val prev: Double? = if (filter == TimeFilter.ALL) null else {
        val ps = periodStart(filter, -1)
        val pe = periodStart(filter, 0)
        all.filter { it.type == TxType.EXPENSE && it.timestamp >= ps && it.timestamp < pe }.sumOf { it.amount }
    }
    val arr = DoubleArray(7)
    val cal = Calendar.getInstance()
    for (t in ex) { cal.timeInMillis = t.timestamp; arr[cal.get(Calendar.DAY_OF_WEEK) - 1] += t.amount }
    val first = Calendar.getInstance().firstDayOfWeek
    val order = (0 until 7).map { (first - 1 + it) % 7 }
    val sym = DateFormatSymbols.getInstance()
    val wdLabels = order.map { sym.shortWeekdays[it + 1].take(3) }
    val wdValues = order.map { arr[it] }
    val mx = wdValues.maxOrNull() ?: 0.0
    val best = if (mx > 0.0) wdValues.indexOf(mx) else -1
    val busiest = if (best >= 0) sym.weekdays[order[best] + 1] else "—"
    return Insights(
        total, income, prev, slices, avg, projection,
        ex.map { dayStart(it.timestamp) }.toSet().size, busiest, wdLabels, wdValues, best,
        ex.maxByOrNull { it.amount }, if (ex.isEmpty()) 0.0 else total / ex.size, txs.size
    )
}

fun buildTrend(filter: TimeFilter, all: List<ExpenseTx>): List<Bucket> {
    val starts = ArrayList<Long>()
    val labels = ArrayList<String>()
    val c = midnight(Calendar.getInstance())
    when (filter) {
        TimeFilter.TODAY -> {
            val base = periodStart(TimeFilter.TODAY)
            val names = listOf("12a", "3a", "6a", "9a", "12p", "3p", "6p", "9p")
            for (i in 0 until 8) { starts.add(base + i * 3 * 3600000L); labels.add(names[i]) }
            starts.add(base + 24 * 3600000L)
        }
        TimeFilter.WEEK -> {
            c.timeInMillis = periodStart(TimeFilter.WEEK)
            repeat(7) { starts.add(c.timeInMillis); labels.add(SimpleDateFormat("EEE", Locale.getDefault()).format(Date(c.timeInMillis)).take(3)); c.add(Calendar.DAY_OF_MONTH, 1) }
            starts.add(c.timeInMillis)
        }
        TimeFilter.MONTH -> {
            c.timeInMillis = periodStart(TimeFilter.MONTH)
            val days = c.getActualMaximum(Calendar.DAY_OF_MONTH)
            for (i in 1..days) { starts.add(c.timeInMillis); labels.add(i.toString()); c.add(Calendar.DAY_OF_MONTH, 1) }
            starts.add(c.timeInMillis)
        }
        TimeFilter.YEAR -> {
            c.timeInMillis = periodStart(TimeFilter.YEAR)
            repeat(12) { starts.add(c.timeInMillis); labels.add(monthFmt.format(Date(c.timeInMillis)).take(3)); c.add(Calendar.MONTH, 1) }
            starts.add(c.timeInMillis)
        }
        TimeFilter.ALL -> {
            c.timeInMillis = periodStart(TimeFilter.MONTH)
            c.add(Calendar.MONTH, -11)
            repeat(12) { starts.add(c.timeInMillis); labels.add(monthFmt.format(Date(c.timeInMillis)).take(3)); c.add(Calendar.MONTH, 1) }
            starts.add(c.timeInMillis)
        }
    }
    val n = labels.size
    val sums = DoubleArray(n)
    for (t in all) {
        if (t.type != TxType.EXPENSE || t.timestamp < starts[0] || t.timestamp >= starts[n]) continue
        var i = 0
        while (i < n - 1 && t.timestamp >= starts[i + 1]) i++
        sums[i] += t.amount
    }
    return (0 until n).map { Bucket(labels[it], sums[it]) }
}

fun buildHeat(all: List<ExpenseTx>): Heat {
    val c = midnight(Calendar.getInstance())
    val todayMs = c.timeInMillis
    c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek)
    c.add(Calendar.DAY_OF_MONTH, -28)
    val start = c.timeInMillis
    val byDay = all.filter { it.type == TxType.EXPENSE && it.timestamp >= start }
        .groupBy { dayStart(it.timestamp) }.mapValues { e -> e.value.sumOf { it.amount } }
    val arr = DoubleArray(35)
    var max = 0.0
    var today = -1
    for (i in 0 until 35) {
        val ms = c.timeInMillis
        if (ms > todayMs) arr[i] = -1.0 else { arr[i] = byDay[ms] ?: 0.0; if (arr[i] > max) max = arr[i] }
        if (ms == todayMs) today = i
        c.add(Calendar.DAY_OF_MONTH, 1)
    }
    return Heat(arr, max, today)
}

fun exportCsv(context: Context, txs: List<ExpenseTx>, catMap: Map<String, Category>) {
    val d = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val t = SimpleDateFormat("HH:mm", Locale.US)
    val sb = StringBuilder("Date,Time,Type,Category,Note,Amount\n")
    for (x in txs) {
        sb.append(d.format(Date(x.timestamp))).append(',').append(t.format(Date(x.timestamp))).append(',')
            .append(x.type.name).append(',').append(catMap[x.categoryId]?.name ?: "Unknown").append(',')
            .append("\"").append(x.title.replace("\"", "\"\"")).append("\"").append(',')
            .append(trimAmount(x.amount)).append('\n')
    }
    val i = Intent(Intent.ACTION_SEND)
    i.type = "text/plain"
    i.putExtra(Intent.EXTRA_SUBJECT, "Expense Tracker Pro export")
    i.putExtra(Intent.EXTRA_TEXT, sb.toString())
    context.startActivity(Intent.createChooser(i, "Export records"))
}

private fun idxFor(x: Float, w: Float, n: Int): Int =
    if (n <= 1) 0 else (x / (w / n)).toInt().coerceIn(0, n - 1)

private fun DrawScope.label(tm: TextMeasurer, text: String, cx: Float, y: Float, color: Color) {
    val r = tm.measure(text, TextStyle(color = color, fontSize = 10.sp))
    drawText(r, topLeft = Offset(cx - r.size.width / 2f, y))
}

// ==========================================================
// 5. MODIFIERS
// ==========================================================
@Composable
fun Modifier.pressable(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    val haptic = LocalHapticFeedback.current
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(
            interactionSource = source,
            indication = null,
            onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
        )
}

@Composable
fun Modifier.entrance(delayMs: Int = 0): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 40f }
}

fun Modifier.glassBorder(shape: Shape, alpha: Float = 0.16f): Modifier =
    this.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha), Color.White.copy(0.03f))), shape)

@Composable
fun Aurora() {
    val t = rememberInfiniteTransition(label = "aurora")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse), label = "p")
    Box(
        Modifier.fillMaxSize().drawBehind {
            val w = size.width
            val h = size.height
            val c1 = Offset(w * (0.1f + 0.5f * p), h * 0.05f)
            val c2 = Offset(w * (0.95f - 0.5f * p), h * 0.38f)
            drawCircle(Brush.radialGradient(colors = listOf(AccentNeon.copy(0.30f), Color.Transparent), center = c1, radius = w * 0.85f), radius = w * 0.85f, center = c1)
            drawCircle(Brush.radialGradient(colors = listOf(AccentPurple.copy(0.18f), Color.Transparent), center = c2, radius = w * 0.7f), radius = w * 0.7f, center = c2)
        }
    )
}

// ==========================================================
// 6. ENTRY
// ==========================================================
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { MaterialTheme(colorScheme = AppColors) { SpendFlowApp() } }
    }
}

@Composable
fun SpendFlowApp(vm: SpendViewModel = viewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.init(context) }

    val txs by vm.transactions.collectAsState()
    val categories by vm.categories.collectAsState()
    val budget by vm.budget.collectAsState()
    val guideSeen by vm.guideSeen.collectAsState()
    val debts by vm.debts.collectAsState()
    val privacyMode by vm.privacyMode.collectAsState()

    var tab by rememberSaveable { mutableStateOf(0) }
    var filterName by rememberSaveable { mutableStateOf(TimeFilter.MONTH.name) }
    val timeFilter = TimeFilter.valueOf(filterName)
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ExpenseTx?>(null) }
    var showGuide by remember { mutableStateOf(false) }
    var showBudget by remember { mutableStateOf(false) }
    var showDebt by remember { mutableStateOf(false) }
    var editingDebt by remember { mutableStateOf<Debt?>(null) }

    var showCatEditor by remember { mutableStateOf(false) }
    var editingCat by remember { mutableStateOf<Category?>(null) }
    var pendingBackup by remember { mutableStateOf<ParsedBackup?>(null) }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf<TxType?>(null) }
    var payFilter by remember { mutableStateOf<PayMode?>(null) }
    var catFilter by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(guideSeen) { if (guideSeen == false) showGuide = true }

    val homeState = rememberLazyListState()
    val statsState = rememberLazyListState()
    val debtsState = rememberLazyListState()
    val vaultState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val showToast: (String) -> Unit = { msg ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    val saveJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val json = vm.exportBackupJson()
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                        ?: error("Unable to open file")
                }
                launch(Dispatchers.Main) {
                    if (ok.isSuccess) showToast("JSON backup saved successfully")
                    else showToast("Could not save JSON: " + (ok.exceptionOrNull()?.message ?: "error"))
                }
            }
        }
    }

    val openJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Unable to read file")
                    parseFullBackupJson(raw).getOrThrow()
                }
                launch(Dispatchers.Main) {
                    res.onSuccess { pendingBackup = it }
                        .onFailure { showToast("Invalid backup file: " + (it.message ?: "error")) }
                }
            }
        }
    }

    val catMap = remember(categories) { categories.associateBy { it.id } }
    val filtered = remember(txs, timeFilter) {
        val s = periodStart(timeFilter)
        val e = periodEnd(timeFilter, s)
        txs.filter { it.timestamp >= s && it.timestamp < e }
    }

    val deleteWithUndo: (ExpenseTx) -> Unit = { tx ->
        vm.deleteTransaction(tx.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Record deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.upsertTransaction(tx)
        }
    }

    val deleteDebtWithUndo: (Debt) -> Unit = { d ->
        vm.deleteDebt(d.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Debt deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.upsertDebt(d)
        }
    }

    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }

    CompositionLocalProvider(LocalPrivacy provides privacyMode) {
        Box(Modifier.fillMaxSize().background(BgOLED)) {
            Aurora()
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(snackbar, modifier = Modifier.navigationBarsPadding().padding(bottom = 96.dp)) { data ->
                        Snackbar(
                            snackbarData = data, shape = RoundedCornerShape(18.dp),
                            containerColor = SurfaceElevated, contentColor = TextPrimary, actionColor = AccentNeon,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                }
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Header(
                            privacyMode = privacyMode,
                            onTogglePrivacy = { vm.setPrivacyMode(!privacyMode) },
                            onGuide = { showGuide = true }
                        )
                        if (tab == 0 || tab == 1) FilterRow(timeFilter) { filterName = it.name }
                        Spacer(Modifier.height(12.dp))
                        AnimatedContent(
                            targetState = tab, modifier = Modifier.weight(1f),
                            transitionSpec = {
                                val dir = if (targetState > initialState) 1 else -1
                                (fadeIn(tween(240)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 9 * dir }) togetherWith
                                    (fadeOut(tween(150)) + slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 9 * dir })
                            },
                            label = "tab"
                        ) { t ->
                            when (t) {
                                0 -> HomeScreen(
                                    txs = filtered,
                                    categories = categories,
                                    catMap = catMap,
                                    period = timeFilter.label,
                                    state = homeState,
                                    searchQuery = searchQuery,
                                    onSearchQuery = { searchQuery = it },
                                    typeFilter = typeFilter,
                                    onTypeFilter = { typeFilter = it },
                                    payFilter = payFilter,
                                    onPayFilter = { payFilter = it },
                                    catFilter = catFilter,
                                    onCatFilter = { catFilter = it },
                                    onClearFilters = { searchQuery = ""; typeFilter = null; payFilter = null; catFilter = null },
                                    onEdit = { editing = it },
                                    onDelete = deleteWithUndo
                                )
                                1 -> InsightsScreen(
                                    timeFilter, filtered, txs, catMap, budget, statsState,
                                    onEditBudget = { showBudget = true },
                                    onExport = { exportCsv(context, filtered, catMap) }
                                )
                                2 -> DebtsScreen(debts, debtsState) { editingDebt = it; showDebt = true }
                                else -> VaultScreen(
                                    txCount = txs.size,
                                    debtCount = debts.size,
                                    categories = categories,
                                    txs = txs,
                                    budget = budget,
                                    privacyMode = privacyMode,
                                    state = vaultState,
                                    onTogglePrivacy = vm::setPrivacyMode,
                                    onSaveJsonFile = { saveJsonLauncher.launch(defaultBackupFilename()) },
                                    onRestoreJsonFile = { openJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                    onShareJson = { shareJsonBackup(context, vm.exportBackupJson()) },
                                    onExportCsv = { exportCsv(context, txs, catMap) },
                                    onEditBudget = { showBudget = true },
                                    onAddCategory = { editingCat = null; showCatEditor = true },
                                    onEditCategory = { editingCat = it; showCatEditor = true },
                                    onOpenGuide = { showGuide = true }
                                )
                            }
                        }
                    }
                    FloatingNav4(
                        selected = tab,
                        pendingDebts = debts.count { !it.settled },
                        onSelect = { tab = it },
                        onAdd = {
                            if (tab == 2) { editingDebt = null; showDebt = true }
                            else { editing = null; showAdd = true }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }

    if (showAdd || editing != null) {
        AddTxSheet(
            categories = categories, editing = editing,
            onDismiss = { showAdd = false; editing = null },
            onSave = vm::upsertTransaction, onDelete = deleteWithUndo, onAddCategory = vm::addCategory
        )
    }
    if (showBudget) BudgetDialog(budget, { showBudget = false }, vm::setBudget)
    if (showDebt) {
        DebtSheet(
            editing = editingDebt,
            shops = remember(debts) { debts.map { it.shop.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() } },
            onDismiss = { showDebt = false; editingDebt = null },
            onSave = vm::upsertDebt, onDelete = deleteDebtWithUndo
        )
    }
    if (showCatEditor) {
        val target = editingCat
        EditCategorySheet(
            editing = target,
            canDelete = categories.size > 1,
            usageCount = if (target != null) txs.count { it.categoryId == target.id } else 0,
            onDismiss = { showCatEditor = false; editingCat = null },
            onSave = { c ->
                if (target == null) { vm.addCategory(c); showToast("Category created") }
                else { vm.updateCategory(c); showToast("Category updated") }
            },
            onDelete = { c ->
                if (vm.deleteCategory(c.id)) {
                    if (catFilter == c.id) catFilter = null
                    showToast("Category deleted")
                }
            }
        )
    }
    pendingBackup?.let { b ->
        RestoreConfirmDialog(
            backup = b,
            onDismiss = { pendingBackup = null },
            onMerge = {
                vm.applyRestore(b, replace = false)
                pendingBackup = null
                showToast("Backup merged successfully")
            },
            onReplace = {
                vm.applyRestore(b, replace = true)
                pendingBackup = null
                showToast("Backup restored successfully")
            }
        )
    }
    if (showGuide) GuideSheet { showGuide = false; vm.markGuideSeen() }
}

// ==========================================================
// 7. HEADER + FILTERS
// ==========================================================
@Composable
fun GlassIconButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).pressable(onClick).clip(CircleShape).background(SurfaceDark).glassBorder(CircleShape),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = TextPrimary, modifier = Modifier.size(20.dp)) }
}

@Composable
fun Header(privacyMode: Boolean, onTogglePrivacy: () -> Unit, onGuide: () -> Unit) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Good night"
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(22.dp, 12.dp, 22.dp, 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(greeting, color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                "Expense Tracker Pro",
                color = TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.Black,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).pressable(onTogglePrivacy).clip(CircleShape)
                    .background(if (privacyMode) AccentNeon.copy(0.28f) else SurfaceDark)
                    .glassBorder(CircleShape, if (privacyMode) 0.35f else 0.16f),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (privacyMode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    "Privacy mode",
                    tint = if (privacyMode) Color.White else TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            GlassIconButton(Icons.Rounded.Info, "Guide", onGuide)
        }
    }
}

@Composable
fun FilterRow(selected: TimeFilter, onSelect: (TimeFilter) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 24.dp)) {
        items(TimeFilter.entries, key = { it.name }) { f ->
            val sel = f == selected
            val bg by animateColorAsState(if (sel) Color.White else SurfaceDark, label = "fbg")
            val tc by animateColorAsState(if (sel) Color.Black else TextMuted, label = "ftc")
            Box(
                Modifier.pressable { onSelect(f) }
                    .clip(RoundedCornerShape(14.dp)).background(bg)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(16.dp, 10.dp)
            ) { Text(f.label, color = tc, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        }
    }
}

// ==========================================================
// 8. HOME
// ==========================================================
@Composable
fun HomeScreen(
    txs: List<ExpenseTx>,
    categories: List<Category>,
    catMap: Map<String, Category>,
    period: String,
    state: LazyListState,
    searchQuery: String,
    onSearchQuery: (String) -> Unit,
    typeFilter: TxType?,
    onTypeFilter: (TxType?) -> Unit,
    payFilter: PayMode?,
    onPayFilter: (PayMode?) -> Unit,
    catFilter: String?,
    onCatFilter: (String?) -> Unit,
    onClearFilters: () -> Unit,
    onEdit: (ExpenseTx) -> Unit,
    onDelete: (ExpenseTx) -> Unit
) {
    val hide = LocalPrivacy.current
    val income = remember(txs) { txs.filter { it.type == TxType.INCOME }.sumOf { it.amount } }
    val expense = remember(txs) { txs.filter { it.type == TxType.EXPENSE }.sumOf { it.amount } }
    val isFiltering = searchQuery.isNotBlank() || typeFilter != null || payFilter != null || catFilter != null

    val shownTxs = remember(txs, searchQuery, typeFilter, payFilter, catFilter, catMap) {
        val q = searchQuery.trim().lowercase()
        txs.filter { tx ->
            (typeFilter == null || tx.type == typeFilter) &&
                (payFilter == null || tx.payMode == payFilter) &&
                (catFilter == null || tx.categoryId == catFilter) &&
                (q.isEmpty() ||
                    tx.title.lowercase().contains(q) ||
                    (catMap[tx.categoryId]?.name?.lowercase()?.contains(q) == true) ||
                    (tx.payMode?.label?.lowercase()?.contains(q) == true) ||
                    trimAmount(tx.amount).contains(q))
        }
    }
    val entries = remember(shownTxs) { buildEntries(shownTxs) }
    val filteredNet = remember(shownTxs) {
        shownTxs.sumOf { if (it.type == TxType.INCOME) it.amount else -it.amount }
    }

    LazyColumn(
        state = state, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "hero") { HeroCard(income - expense, income, expense, period) }
        item(key = "search_bar") {
            SearchFilterBar(
                query = searchQuery, onQuery = onSearchQuery,
                typeFilter = typeFilter, onType = onTypeFilter,
                payFilter = payFilter, onPay = onPayFilter,
                catFilter = catFilter, onCat = onCatFilter,
                categories = categories, onClearAll = onClearFilters
            )
        }
        item(key = "title") {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Activity", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                if (isFiltering) {
                    Text(
                        shownTxs.size.toString() + " matches • " + fmtSignedAmt(filteredNet, hide, forcePlus = true),
                        color = AccentNeon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(txs.size.toString() + " records", color = TextMuted, fontSize = 12.sp)
                }
            }
        }
        if (entries.isEmpty()) {
            item(key = "empty") {
                if (isFiltering) EmptyState("No matching records", "Try adjusting your search or filters")
                else EmptyState("Nothing here yet", "Tap + to add your first record")
            }
        } else {
            itemsIndexed(entries, key = { _, e -> e.key }, contentType = { _, e -> if (e is DayHeader) 0 else 1 }) { index, entry ->
                val enter = if (index < 9) Modifier.entrance(index * 35) else Modifier
                when (entry) {
                    is DayHeader -> DayHeaderRow(entry, Modifier.animateItem().then(enter))
                    is TxEntry -> TxRow(entry.tx, catMap[entry.tx.categoryId], onEdit, onDelete, Modifier.animateItem().then(enter))
                }
            }
        }
    }
}

@Composable
fun AnimatedAmount(value: Double, fontSize: TextUnit, color: Color) {
    val hide = LocalPrivacy.current
    val shown by animateFloatAsState(value.toFloat(), tween(700, easing = FastOutSlowInEasing), label = "amt")
    val text = if (abs(shown - value.toFloat()) < 0.5f) value else shown.toDouble()
    Text(fmtAmt(text, hide), color = color, fontSize = fontSize, fontWeight = FontWeight.Black, maxLines = 1)
}

@Composable
fun HeroCard(balance: Double, income: Double, expense: Double, period: String) {
    val shape = RoundedCornerShape(32.dp)
    val t = rememberInfiniteTransition(label = "sheen")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, delayMillis = 2600, easing = LinearEasing)), label = "p")
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF4338CA), Color(0xFF7C3AED), Color(0xFFC026D3))))
            .drawBehind {
                drawCircle(Color.White.copy(0.10f), size.width * 0.45f, Offset(size.width * 0.95f, -size.height * 0.1f))
                drawCircle(Color.White.copy(0.06f), size.width * 0.35f, Offset(size.width * 0.05f, size.height * 1.1f))
                val x = size.width * (-0.4f + 1.8f * p)
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(0.14f), Color.Transparent),
                        start = Offset(x, 0f), end = Offset(x + size.width * 0.35f, size.height * 0.6f)
                    )
                )
            }
            .glassBorder(shape, 0.3f).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column {
                Text("Total balance", color = Color.White.copy(0.72f), fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                AnimatedAmount(balance, 38.sp, Color.White)
            }
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(0.22f)).padding(10.dp, 6.dp)) {
                Text(period, color = Color.White.copy(0.85f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillCard(Modifier.weight(1f), "Income", income, IncomeNeon, Icons.Rounded.SouthWest)
            PillCard(Modifier.weight(1f), "Spent", expense, ExpenseNeon, Icons.Rounded.NorthEast)
        }
    }
}

@Composable
fun PillCard(modifier: Modifier, label: String, amt: Double, color: Color, icon: ImageVector) {
    val hide = LocalPrivacy.current
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(0.22f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(color.copy(0.22f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(label, color = Color.White.copy(0.65f), fontSize = 11.sp)
            Text(fmtAmt(amt, hide), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun DayHeaderRow(h: DayHeader, modifier: Modifier = Modifier) {
    val hide = LocalPrivacy.current
    Row(
        modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(h.label.uppercase(), color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(fmtSignedAmt(h.net, hide, forcePlus = true), color = if (h.net > 0) IncomeNeon else TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TxRow(tx: ExpenseTx, cat: Category?, onEdit: (ExpenseTx) -> Unit, onDelete: (ExpenseTx) -> Unit, modifier: Modifier = Modifier) {
    val hide = LocalPrivacy.current
    val haptic = LocalHapticFeedback.current
    val curTx by rememberUpdatedState(tx)
    val curDelete by rememberUpdatedState(onDelete)
    val curEdit by rememberUpdatedState(onEdit)
    val dismissState = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        if (v == SwipeToDismissBoxValue.EndToStart) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            curDelete(curTx)
            true
        } else false
    })
    val tint = cat?.let { decodeColor(it.color) } ?: TextMuted
    val shape = RoundedCornerShape(22.dp)
    val whenText = remember(tx.timestamp) { dateTimeFmt.format(Date(tx.timestamp)) }

    SwipeToDismissBox(
        state = dismissState, modifier = modifier,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                Box(
                    Modifier.fillMaxSize().clip(shape).background(ExpenseNeon.copy(0.92f)).padding(end = 26.dp),
                    contentAlignment = Alignment.CenterEnd
                ) { Icon(Icons.Rounded.Delete, null, tint = Color.White) }
            }
        }
    ) {
        Row(
            Modifier.fillMaxWidth().pressable { curEdit(curTx) }
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(tint.copy(0.12f), SurfaceDark, SurfaceDark)))
                .glassBorder(shape, 0.10f).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(listOf(tint.copy(0.34f), tint.copy(0.12f)))),
                contentAlignment = Alignment.Center
            ) { Icon(CategoryIcons[cat?.iconKey] ?: Icons.Rounded.Category, null, tint = tint) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tx.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        (cat?.name ?: "Unknown") + " • " + whenText,
                        color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    tx.payMode?.let { PayModeBadge(it) }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                (if (tx.type == TxType.INCOME) "+" else "-") + fmtAmt(tx.amount, hide),
                color = if (tx.type == TxType.INCOME) IncomeNeon else TextPrimary,
                fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1
            )
        }
    }
}

@Composable
fun EmptyState(title: String, sub: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(SurfaceDark).glassBorder(CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ReceiptLong, null, tint = TextMuted, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(sub, color = TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

// ==========================================================
// 9. INSIGHTS
// ==========================================================
@Composable
fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(modifier.clip(shape).background(SurfaceDark).glassBorder(shape, 0.12f).padding(padding), content = content)
}

@Composable
fun SectionTitle(text: String, sub: String = "") {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        if (sub.isNotEmpty()) Text(sub, color = TextMuted, fontSize = 12.sp)
    }
}

@Composable
fun InsightsScreen(
    filter: TimeFilter, txs: List<ExpenseTx>, allTxs: List<ExpenseTx>, catMap: Map<String, Category>,
    budget: Double, state: LazyListState, onEditBudget: () -> Unit, onExport: () -> Unit
) {
    val ins = remember(filter, txs, allTxs, catMap) { computeInsights(filter, txs, allTxs, catMap) }
    val trend = remember(filter, allTxs) { buildTrend(filter, allTxs) }
    val heat = remember(allTxs) { buildHeat(allTxs) }
    val monthSpent = remember(allTxs) {
        val s = periodStart(TimeFilter.MONTH)
        val e = periodEnd(TimeFilter.MONTH, s)
        allTxs.filter { it.type == TxType.EXPENSE && it.timestamp >= s && it.timestamp < e }.sumOf { it.amount }
    }
    val hide = LocalPrivacy.current
    val tiles = remember(ins, hide) {
        val top = ins.slices.firstOrNull()
        listOf(
            Tile(Icons.Rounded.Bolt, "Avg / day", fmtAmt(ins.avgPerDay, hide), "this period", Amber),
            if (ins.projection != null) Tile(Icons.Rounded.ShowChart, "Projected", fmtAmt(ins.projection, hide), "at this pace", Sky)
            else Tile(Icons.Rounded.Today, "Active days", ins.activeDays.toString(), "with spending", Sky),
            Tile(Icons.Rounded.Category, "Top category", top?.cat?.name ?: "—",
                if (top != null && ins.total > 0) (top.amount / ins.total * 100).roundToInt().toString() + "% of spend" else "no data",
                top?.cat?.let { decodeColor(it.color) } ?: AccentNeon),
            Tile(Icons.Rounded.CalendarToday, "Busiest day", ins.busiestDay, "most spending", AccentPurple),
            Tile(Icons.Rounded.Flag, "Biggest spend", fmtAmt(ins.biggest?.amount ?: 0.0, hide), ins.biggest?.title ?: "—", ExpenseNeon),
            Tile(Icons.Rounded.Savings, "Savings rate",
                if (ins.income > 0) ((ins.income - ins.total) / ins.income * 100).roundToInt().toString() + "%" else "—",
                "of income kept", IncomeNeon)
        )
    }

    LazyColumn(
        state = state, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Insights", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    Text(filter.label, color = TextMuted, fontSize = 12.sp)
                }
                Row(
                    Modifier.pressable(onExport).clip(RoundedCornerShape(14.dp)).background(SurfaceDark).glassBorder(RoundedCornerShape(14.dp)).padding(12.dp, 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Share, null, tint = AccentNeon, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export CSV", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (allTxs.isEmpty()) {
            item(key = "none") { EmptyState("No data yet", "Add a few records to unlock insights") }
        } else {
            item(key = "overview") { OverviewCard(filter.label, ins.total, ins.income, ins.prevTotal) }
            item(key = "trend") { TrendCard(trend) }
            item(key = "budget") { BudgetCard(monthSpent, budget, onEditBudget) }
            item(key = "tiles_title") { SectionTitle("Smart insights") }
            item(key = "tiles") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    tiles.chunked(2).forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEachIndexed { c, t -> InsightTile(Modifier.weight(1f).entrance((r * 2 + c) * 70), t) }
                        }
                    }
                }
            }
            item(key = "donut") { DonutCard(ins.slices, ins.total) }
            item(key = "cats_title") { SectionTitle("Category breakdown", ins.slices.size.toString() + " categories") }
            if (ins.slices.isEmpty()) item(key = "cats_empty") { EmptyState("No spending in this period", "Try another time filter") }
            else items(ins.slices, key = { "cat_" + it.id }) { CategoryRow(it, ins.total) }
            item(key = "weekday") {
                BarsCard(
                    "Weekday pattern", if (ins.wdBest >= 0) "Peak: " + ins.wdLabels[ins.wdBest] else "",
                    ins.wdLabels, ins.wdValues, ins.wdBest
                )
            }
            item(key = "heat") { HeatmapCard(heat, ins.wdLabels) }
        }
    }
}

@Composable
fun OverviewCard(label: String, total: Double, income: Double, prev: Double?) {
    val shape = RoundedCornerShape(30.dp)
    val delta: Double? = if (prev != null && prev > 0.0) (total - prev) / prev * 100.0 else null
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF0B1020))))
            .drawBehind { drawCircle(AccentNeon.copy(0.20f), size.width * 0.5f, Offset(size.width, 0f)) }
            .glassBorder(shape, 0.2f).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column {
                Text("Spent • " + label, color = TextMuted, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                AnimatedAmount(total, 34.sp, TextPrimary)
            }
            if (delta != null) {
                val up = delta > 0
                val col = if (up) ExpenseNeon else IncomeNeon
                Column(horizontalAlignment = Alignment.End) {
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(col.copy(0.18f)).padding(10.dp, 6.dp)) {
                        Text((if (up) "▲ " else "▼ ") + abs(delta).roundToInt().toString() + "%", color = col, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("vs previous", color = TextMuted, fontSize = 10.sp)
                }
            }
        }
        val hide = LocalPrivacy.current
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MiniStat(Modifier.weight(1f), "Income", fmtAmt(income, hide), IncomeNeon)
            MiniStat(Modifier.weight(1f), "Net", fmtAmt(income - total, hide), if (income - total >= 0) IncomeNeon else ExpenseNeon)
        }
    }
}

@Composable
fun MiniStat(modifier: Modifier, label: String, value: String, color: Color) {
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(0.05f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, color = TextMuted, fontSize = 11.sp)
            Text(value, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun TrendCard(buckets: List<Bucket>) {
    val n = buckets.size
    val progress = remember { Animatable(0f) }
    LaunchedEffect(buckets) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
    }
    var sel by remember(buckets) { mutableStateOf(-1) }
    val maxV = remember(buckets) { (buckets.maxOfOrNull { it.amount } ?: 0.0).coerceAtLeast(1.0) }
    val total = remember(buckets) { buckets.sumOf { it.amount } }
    val tm = rememberTextMeasurer()
    val step = if (n > 12) 5 else 1

    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Spending trend", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                val hide = LocalPrivacy.current
                Text(
                    if (sel in 0 until n) buckets[sel].label + " • " + fmtAmt(buckets[sel].amount, hide) else "Tap or drag to explore",
                    color = if (sel >= 0) AccentNeon else TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Text(fmtAmt(total, LocalPrivacy.current), color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Canvas(
            Modifier.fillMaxWidth().height(170.dp)
                .pointerInput(n) { detectTapGestures { o -> sel = idxFor(o.x, size.width.toFloat(), n) } }
                .pointerInput(n) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> sel = idxFor(o.x, size.width.toFloat(), n) },
                        onHorizontalDrag = { ch, _ -> sel = idxFor(ch.position.x, size.width.toFloat(), n); ch.consume() }
                    )
                }
        ) {
            val w = size.width
            val ch = size.height - 20.dp.toPx()
            val top = 10.dp.toPx()
            fun px(i: Int) = (i + 0.5f) * w / n
            fun py(v: Double) = ch - (v / maxV).toFloat() * (ch - top)
            for (g in 0..3) {
                val y = top + (ch - top) * g / 3f
                drawLine(Color.White.copy(0.05f), Offset(0f, y), Offset(w, y), 1.dp.toPx())
            }
            val line = Path()
            val fill = Path()
            for (i in 0 until n) {
                val x = px(i)
                val y = py(buckets[i].amount)
                if (i == 0) { line.moveTo(x, y); fill.moveTo(x, ch); fill.lineTo(x, y) }
                else {
                    val x0 = px(i - 1)
                    val y0 = py(buckets[i - 1].amount)
                    val cx = (x0 + x) / 2f
                    line.cubicTo(cx, y0, cx, y, x, y)
                    fill.cubicTo(cx, y0, cx, y, x, y)
                }
            }
            fill.lineTo(px(n - 1), ch)
            fill.close()
            clipRect(0f, 0f, w * progress.value, size.height) {
                drawPath(fill, Brush.verticalGradient(listOf(AccentNeon.copy(0.38f), Color.Transparent), startY = top, endY = ch))
                drawPath(line, Brush.horizontalGradient(listOf(AccentNeon, AccentPurple)), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (sel in 0 until n) {
                val x = px(sel)
                val y = py(buckets[sel].amount)
                drawLine(Color.White.copy(0.25f), Offset(x, top), Offset(x, ch), 1.5.dp.toPx())
                drawCircle(Color.White, 7.dp.toPx(), Offset(x, y))
                drawCircle(AccentNeon, 4.dp.toPx(), Offset(x, y))
            }
            for (i in 0 until n) {
                if (i % step == 0) label(tm, buckets[i].label, px(i), ch + 6.dp.toPx(), if (i == sel) TextPrimary else TextMuted)
            }
        }
    }
}

@Composable
fun BudgetCard(spent: Double, budget: Double, onEdit: () -> Unit) {
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val ratio = if (budget > 0) (spent / budget).toFloat() else 0f
    val anim by animateFloatAsState(if (go) ratio.coerceIn(0f, 1f) else 0f, tween(900, easing = FastOutSlowInEasing), label = "budget")
    val col = when { ratio < 0.75f -> IncomeNeon; ratio < 1f -> Amber; else -> ExpenseNeon }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(col.copy(0.18f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Savings, null, tint = col, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Monthly budget", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Box(Modifier.pressable(onEdit).clip(RoundedCornerShape(12.dp)).background(AccentNeon.copy(0.18f)).padding(12.dp, 7.dp)) {
                Text(if (budget > 0) "Edit" else "Set", color = AccentNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (budget <= 0.0) {
            Text("Set a monthly limit to see how much you can safely spend each day.", color = TextMuted, fontSize = 13.sp)
        } else {
            val c = Calendar.getInstance()
            val daysLeft = c.getActualMaximum(Calendar.DAY_OF_MONTH) - c.get(Calendar.DAY_OF_MONTH) + 1
            val remaining = budget - spent
            val hide = LocalPrivacy.current
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmtAmt(spent, hide), color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Black)
                Text("  of " + fmtAmt(budget, hide), color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(SurfaceElevated)) {
                Box(
                    Modifier.fillMaxWidth(anim.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(col.copy(0.6f), col)))
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (remaining >= 0) fmtAmt(remaining, hide) + " left • safe to spend " + fmtAmt(remaining / daysLeft, hide) + " / day"
                else "Over budget by " + fmtAmt(-remaining, hide),
                color = col, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun InsightTile(modifier: Modifier, t: Tile) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.clip(shape)
            .background(Brush.linearGradient(listOf(t.color.copy(0.14f), SurfaceDark)))
            .glassBorder(shape, 0.12f).padding(14.dp)
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(t.color.copy(0.2f)), contentAlignment = Alignment.Center) {
            Icon(t.icon, null, tint = t.color, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(t.value, color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(t.label, color = TextPrimary.copy(0.8f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(t.sub, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DonutCard(slices: List<CatSlice>, total: Double) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(total, slices.size) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
    }
    GlassCard(Modifier.fillMaxWidth(), padding = 28.dp) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 26.dp.toPx()
                    val tl = Offset(sw / 2f, sw / 2f)
                    val sz = Size(size.width - sw, size.height - sw)
                    val p = progress.value
                    if (total <= 0.0 || slices.isEmpty()) {
                        drawArc(SurfaceElevated, 0f, 360f, false, tl, sz, style = Stroke(sw))
                    } else {
                        val gap = if (slices.size > 1) 4f else 0f
                        var rel = 0f
                        slices.forEach { s ->
                            val full = (s.amount / total * 360.0).toFloat()
                            val sweep = (full - gap).coerceAtLeast(1f)
                            val tint = s.cat?.let { decodeColor(it.color) } ?: TextMuted
                            drawArc(tint, -90f + (rel + gap / 2f) * p, sweep * p, false, tl, sz, style = Stroke(sw))
                            rel += full
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Spent", color = TextMuted, fontSize = 13.sp)
                    AnimatedAmount(total, 24.sp, TextPrimary)
                }
            }
        }
    }
}

@Composable
fun CategoryRow(slice: CatSlice, total: Double) {
    val tint = slice.cat?.let { decodeColor(it.color) } ?: TextMuted
    val pct = if (total > 0) (slice.amount / total).toFloat() else 0f
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val anim by animateFloatAsState(if (go) pct else 0f, tween(800, easing = FastOutSlowInEasing), label = "bar")
    GlassCard(Modifier.fillMaxWidth(), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(tint.copy(0.18f)), contentAlignment = Alignment.Center) {
                Icon(CategoryIcons[slice.cat?.iconKey] ?: Icons.Rounded.Category, null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(slice.cat?.name ?: "Unknown", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                val hide = LocalPrivacy.current
                Text(
                    (pct * 100).roundToInt().toString() + "% • " + slice.count.toString() + " records • avg " + fmtAmt(slice.amount / slice.count, hide),
                    color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(fmtAmt(slice.amount, LocalPrivacy.current), color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 15.sp)
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(SurfaceElevated)) {
            Box(Modifier.fillMaxWidth(anim.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(tint))
        }
    }
}

@Composable
fun BarsCard(title: String, subtitle: String, labels: List<String>, values: List<Double>, best: Int) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(values) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val maxV = remember(values) { (values.maxOrNull() ?: 0.0).coerceAtLeast(1.0) }
    val tm = rememberTextMeasurer()
    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, color = AccentNeon, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            val n = values.size
            val slot = size.width / n
            val bw = slot * 0.46f
            val ch = size.height - 20.dp.toPx()
            val minH = 6.dp.toPx()
            values.forEachIndexed { i, v ->
                val h = ((v / maxV).toFloat() * ch * progress.value).coerceAtLeast(minH)
                val x = slot * i + (slot - bw) / 2f
                val top = ch - h
                val brush: Brush = when {
                    i == best -> Brush.verticalGradient(listOf(AccentPurple, AccentNeon), startY = top, endY = ch)
                    v > 0 -> SolidColor(Color.White.copy(0.20f))
                    else -> SolidColor(Color.White.copy(0.06f))
                }
                drawRoundRect(brush = brush, topLeft = Offset(x, top), size = Size(bw, h), cornerRadius = CornerRadius(bw / 2f, bw / 2f))
                label(tm, labels[i], slot * (i + 0.5f), ch + 6.dp.toPx(), if (i == best) TextPrimary else TextMuted)
            }
        }
    }
}

@Composable
fun HeatmapCard(h: Heat, wdLabels: List<String>) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(h) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Spending heatmap", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Last 5 weeks", color = TextMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            wdLabels.forEach { Text(it.take(1), Modifier.weight(1f), color = TextMuted, fontSize = 10.sp, textAlign = TextAlign.Center) }
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.3f)) {
            val gap = 6.dp.toPx()
            val cell = (size.width - gap * 6) / 7f
            for (i in 0 until 35) {
                val v = h.amounts[i]
                if (v < 0) continue
                val col = i % 7
                val row = i / 7
                val a = (progress.value * 1.5f - i / 35f * 0.5f).coerceIn(0f, 1f)
                val base = if (v <= 0.0) Color.White.copy(0.05f * a)
                else AccentNeon.copy(alpha = (0.25f + 0.75f * (v / h.max).toFloat()) * a)
                val tl = Offset(col * (cell + gap), row * (cell + gap))
                drawRoundRect(base, tl, Size(cell, cell), CornerRadius(8.dp.toPx(), 8.dp.toPx()))
                if (i == h.todayIndex) drawRoundRect(Color.White.copy(0.8f * a), tl, Size(cell, cell), CornerRadius(8.dp.toPx(), 8.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Brighter = higher spending day • outlined = today", color = TextMuted, fontSize = 11.sp)
    }
}

@Composable
fun BudgetDialog(current: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf(if (current > 0) trimAmount(current) else "") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceElevated, shape = RoundedCornerShape(28.dp),
        title = { Text("Monthly budget", color = TextPrimary, fontWeight = FontWeight.Black) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { s -> val c = s.replace(',', '.'); if (amountRegex.matches(c)) text = c },
                label = { Text("Limit (₹)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(16.dp), colors = fieldColors()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.toDoubleOrNull() ?: 0.0); onDismiss() }) {
                Text("Save", color = AccentNeon, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = { if (current > 0) onSave(0.0); onDismiss() }) {
                Text(if (current > 0) "Remove" else "Cancel", color = TextMuted)
            }
        }
    )
}

// ==========================================================
// 10. FLOATING NAV
// ==========================================================
@Composable
fun FloatingNav(selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p")
    Box(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 28.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(33.dp))
                .background(Color(0xEB121216)).glassBorder(RoundedCornerShape(33.dp), 0.18f)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(0, selected, Icons.Rounded.Home, "Home", onSelect)
            Spacer(Modifier.width(72.dp))
            NavItem(1, selected, Icons.Rounded.PieChart, "Insights", onSelect)
        }
        Box(
            Modifier.offset(y = (-20).dp).size(60.dp)
                .drawBehind {
                    val r = size.minDimension * (0.85f + 0.2f * p)
                    drawCircle(Brush.radialGradient(listOf(AccentNeon.copy(0.35f + 0.2f * p), Color.Transparent)), radius = r)
                }
                .pressable(onClick = onAdd)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(AccentNeon, AccentPurple)))
                .border(1.dp, Color.White.copy(0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Add, "Add record", tint = Color.White, modifier = Modifier.size(30.dp)) }
    }
}

@Composable
fun NavItem(id: Int, selected: Int, icon: ImageVector, label: String, onSelect: (Int) -> Unit) {
    val sel = id == selected
    val tint by animateColorAsState(if (sel) Color.White else TextMuted, label = "navTint")
    val pill by animateColorAsState(if (sel) AccentNeon.copy(0.25f) else Color.Transparent, label = "navPill")
    val s by animateFloatAsState(if (sel) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 400f), label = "navScale")
    Row(
        Modifier.pressable { onSelect(id) }.clip(RoundedCornerShape(20.dp)).background(pill).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp).graphicsLayer { scaleX = s; scaleY = s })
        AnimatedVisibility(visible = sel) {
            Text(label, color = tint, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

// ==========================================================
// 11. SHEETS & DIALOGS
// ==========================================================
@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    focusedBorderColor = AccentNeon, unfocusedBorderColor = Color.White.copy(0.14f),
    focusedContainerColor = SurfaceElevated, unfocusedContainerColor = SurfaceElevated,
    cursorColor = AccentNeon, focusedLabelColor = AccentNeon, unfocusedLabelColor = TextMuted
)

@Composable
fun TypeToggle(type: TxType, onChange: (TxType) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceElevated).padding(4.dp)) {
        listOf(TxType.EXPENSE to "Expense", TxType.INCOME to "Income").forEach { (t, l) ->
            val sel = type == t
            val bg by animateColorAsState(
                if (sel) (if (t == TxType.EXPENSE) ExpenseNeon else IncomeNeon) else Color.Transparent, label = "toggle"
            )
            Box(
                Modifier.weight(1f).pressable { onChange(t) }.clip(RoundedCornerShape(14.dp)).background(bg).padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) { Text(l, color = if (sel) Color.White else TextMuted, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun CategoryChip(c: Category, selected: Boolean, onClick: () -> Unit) {
    val tint = decodeColor(c.color)
    val bg by animateColorAsState(if (selected) tint else SurfaceElevated, label = "chipBg")
    Row(
        Modifier.pressable(onClick).clip(RoundedCornerShape(14.dp)).background(bg)
            .border(1.dp, if (selected) Color.Transparent else BorderSubtle, RoundedCornerShape(14.dp))
            .padding(12.dp, 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(CategoryIcons[c.iconKey] ?: Icons.Rounded.Category, null, tint = if (selected) Color.White else tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(c.name, color = if (selected) Color.White else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun DateChip(icon: ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.pressable(onClick).clip(RoundedCornerShape(16.dp)).background(SurfaceElevated)
            .border(1.dp, Color.White.copy(0.14f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = AccentNeon, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TimeDialog(ts: Long, onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    val c = remember { Calendar.getInstance().also { it.timeInMillis = ts } }
    val st = rememberTimePickerState(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), false)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(28.dp), color = SurfaceElevated) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Select time", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(20.dp))
                TimePicker(state = st)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
                    TextButton(onClick = { onConfirm(st.hour, st.minute) }) { Text("OK", color = AccentNeon, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
fun AddTxSheet(
    categories: List<Category>, editing: ExpenseTx?, onDismiss: () -> Unit,
    onSave: (ExpenseTx) -> Unit, onDelete: (ExpenseTx) -> Unit, onAddCategory: (Category) -> Unit
) {
    var type by remember { mutableStateOf(editing?.type ?: TxType.EXPENSE) }
    var amtStr by remember { mutableStateOf(editing?.let { trimAmount(it.amount) } ?: "") }
    var title by remember { mutableStateOf(editing?.title ?: "") }
    var catId by remember { mutableStateOf(editing?.categoryId ?: "") }
    var payMode by remember { mutableStateOf(editing?.payMode ?: PayMode.UPI) }
    var ts by remember { mutableStateOf(editing?.timestamp ?: System.currentTimeMillis()) }
    var attempted by remember { mutableStateOf(false) }
    var showCatSheet by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    val effectiveCat = categories.firstOrNull { it.id == catId } ?: categories.firstOrNull()
    val amount = amtStr.toDoubleOrNull()
    val badAmount = attempted && (amount == null || amount <= 0.0)

    val save: () -> Unit = {
        if (amount == null || amount <= 0.0 || effectiveCat == null) attempted = true
        else {
            onSave(
                ExpenseTx(
                    id = editing?.id ?: UUID.randomUUID().toString(),
                    title = title.trim().ifBlank { effectiveCat.name },
                    amount = amount, type = type, categoryId = effectiveCat.id, timestamp = ts,
                    payMode = payMode
                )
            )
            close()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = SurfaceDark, scrimColor = Color.Black.copy(0.6f)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (editing == null) "New record" else "Edit record", fontSize = 22.sp, fontWeight = FontWeight.Black, color = TextPrimary)
                if (editing != null) {
                    Box(
                        Modifier.pressable { onDelete(editing); close() }.clip(RoundedCornerShape(12.dp))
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

            TypeToggle(type) { type = it }

            OutlinedTextField(
                value = amtStr,
                onValueChange = { s ->
                    val clean = s.replace(',', '.')
                    if (amountRegex.matches(clean)) amtStr = clean
                },
                label = { Text("Amount") },
                prefix = { Text("₹ ", color = TextMuted, fontSize = 24.sp, fontWeight = FontWeight.Bold) },
                textStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Black, color = TextPrimary),
                isError = badAmount,
                supportingText = if (badAmount) ({ Text("Enter an amount greater than 0") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp), colors = fieldColors()
            )
            OutlinedTextField(
                value = title, onValueChange = { if (it.length <= 60) title = it },
                label = { Text("Note (optional)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = fieldColors()
            )

            PayModeRow(payMode) { payMode = it }

            Text("Date & time", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DateChip(Icons.Rounded.CalendarToday, dayLabel(dayStart(ts), dayStart(System.currentTimeMillis())), Modifier.weight(1.3f)) { showDate = true }
                DateChip(Icons.Rounded.Schedule, formatTime(ts), Modifier.weight(1f)) { showTime = true }
                Box(
                    Modifier.pressable { ts = System.currentTimeMillis() }.clip(RoundedCornerShape(16.dp))
                        .background(AccentNeon.copy(0.18f)).padding(horizontal = 14.dp, vertical = 15.dp)
                ) { Text("Now", color = AccentNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }

            Text("Category", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories, key = { it.id }) { c ->
                    CategoryChip(c, selected = effectiveCat?.id == c.id) { catId = c.id }
                }
                item(key = "new_cat") {
                    Row(
                        Modifier.pressable { showCatSheet = true }.clip(RoundedCornerShape(14.dp))
                            .border(1.dp, AccentNeon.copy(0.6f), RoundedCornerShape(14.dp)).padding(12.dp, 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = AccentNeon, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New", color = AccentNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Box(
                Modifier.fillMaxWidth().height(56.dp).pressable(save).clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.horizontalGradient(
                            if (type == TxType.EXPENSE) listOf(Color(0xFFF43F5E), Color(0xFFE11D48))
                            else listOf(Color(0xFF10B981), Color(0xFF059669))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) { Text(if (editing == null) "Save record" else "Update record", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }

    if (showDate) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localToUtcDay(ts))
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ts = mergeDate(ts, it) }
                    showDate = false
                }) { Text("OK", color = AccentNeon, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel", color = TextMuted) } }
        ) { DatePicker(state = pickerState) }
    }
    if (showTime) {
        TimeDialog(ts, { showTime = false }) { h, m ->
            val cc = Calendar.getInstance()
            cc.timeInMillis = ts
            cc.set(Calendar.HOUR_OF_DAY, h); cc.set(Calendar.MINUTE, m)
            cc.set(Calendar.SECOND, 0); cc.set(Calendar.MILLISECOND, 0)
            ts = cc.timeInMillis
            showTime = false
        }
    }
    if (showCatSheet) AddCategorySheet({ showCatSheet = false }) { onAddCategory(it); catId = it.id }
}

@Composable
fun AddCategorySheet(onDismiss: () -> Unit, onSave: (Category) -> Unit) {
    var name by remember { mutableStateOf("") }
    var iconKey by remember { mutableStateOf(CategoryIcons.keys.first()) }
    var color by remember { mutableStateOf(CategoryColors[0]) }
    var attempted by remember { mutableStateOf(false) }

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
            Text("Create category", fontSize = 20.sp, fontWeight = FontWeight.Black, color = TextPrimary)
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
                        else { onSave(Category(name = name.trim(), iconKey = iconKey, color = color.encode())); close() }
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(AccentNeon, AccentPurple))),
                contentAlignment = Alignment.Center
            ) { Text("Create", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

// ==========================================================
// 12. GUIDE
// ==========================================================
class GuideItem(val icon: ImageVector, val color: Color, val title: String, val text: String)

private val GuideItems = listOf(
    GuideItem(Icons.Rounded.Add, AccentNeon, "Add a record", "Tap the glowing + button. Choose Expense or Income, enter the amount, add an optional note and pick a category."),
    GuideItem(Icons.Rounded.Schedule, Sky, "Date & time", "Every record has a date and time. Tap the date or time chip to log something from the past or future. Tap Now to jump back to the current moment."),
    GuideItem(Icons.Rounded.Edit, Amber, "Edit anything", "Tap any record to change its amount, note, category, type, date or time. Tap Update to save."),
    GuideItem(Icons.Rounded.Delete, ExpenseNeon, "Swipe to delete + Undo", "Swipe a record to the left to delete it. A snackbar appears for a few seconds so you can tap Undo. You can also delete from inside the edit sheet."),
    GuideItem(Icons.Rounded.FilterList, AccentPurple, "Time filters", "Today, This Week, This Month, This Year or All Time. The filter controls the balance card, the list and every Insights chart."),
    GuideItem(Icons.Rounded.Category, Color(0xFFD946EF), "Custom categories", "Tap + New in the add sheet to create a category with your own name, colour and icon. It is selected automatically."),
    GuideItem(Icons.Rounded.AccountBalanceWallet, IncomeNeon, "Balance card", "Shows income minus spending for the chosen period, with separate Income and Spent totals. The numbers count up smoothly."),
    GuideItem(Icons.Rounded.AutoAwesome, AccentNeon, "Insights overview", "Open the Insights tab. The overview card shows total spending and a ▲▼ percentage compared with the previous period (last week, last month and so on)."),
    GuideItem(Icons.Rounded.ShowChart, Sky, "Spending trend", "Tap or drag your finger across the trend chart to see the exact amount for each hour, day or month."),
    GuideItem(Icons.Rounded.Savings, IncomeNeon, "Monthly budget", "Tap Set on the budget card. You will see how much is spent, how much is left and a safe amount you can spend per day. The bar turns amber and red as you approach the limit."),
    GuideItem(Icons.Rounded.Bolt, Amber, "Smart insights", "Six tiles: average per day, projected spend at your current pace, top category, busiest weekday, biggest single spend and savings rate."),
    GuideItem(Icons.Rounded.PieChart, ExpenseNeon, "Category breakdown", "The donut shows where your money goes. Below it, each category lists its share, number of records and average spend."),
    GuideItem(Icons.Rounded.BarChart, AccentPurple, "Weekday pattern & heatmap", "See which weekday you spend most on, and a 5-week heatmap where brighter squares are higher-spending days."),
    GuideItem(Icons.Rounded.Share, Sky, "Export CSV", "Tap Export CSV in Insights to share the records of the selected period to any app, such as email, Drive or WhatsApp."),
    GuideItem(Icons.Rounded.Search, AccentNeon, "Search, filters & payment tags", "Use the search bar on Home to find notes, categories or amounts. Tap the filter icon to slice by Expense/Income, UPI/Cash/Card or category."),
    GuideItem(Icons.Rounded.Storefront, Amber, "Udhaar (Debts)", "Open the Udhaar tab in the bottom dock. Debts are grouped by shop with totals. Tap + on Udhaar to log credit, record partial payments or mark Paid in full."),
    GuideItem(Icons.Rounded.VisibilityOff, AccentPurple, "Privacy mode", "Tap the eye icon at the top (or toggle inside Vault) to instantly hide all ₹ amounts as ₹•••• when someone is nearby."),
    GuideItem(Icons.Rounded.Widgets, IncomeNeon, "Vault: JSON backup & categories", "Open Vault to save a complete .json backup file to your phone or Drive, restore/merge any backup anytime, and edit or delete categories."),
    GuideItem(Icons.Rounded.Favorite, ExpenseNeon, "Private & offline", "All data stays on your phone. Nothing is uploaded. You can reopen this guide any time with the info button at the top.")
)

@Composable
fun GuideCard(g: GuideItem, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.horizontalGradient(listOf(g.color.copy(0.12f), SurfaceElevated)))
            .glassBorder(shape, 0.12f).padding(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(g.color.copy(0.2f)), contentAlignment = Alignment.Center) {
            Icon(g.icon, null, tint = g.color, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(g.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(3.dp))
            Text(g.text, color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
fun GuideSheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = SurfaceDark, scrimColor = Color.Black.copy(0.6f)
    ) {
        LazyColumn(
            contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "intro") {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(72.dp).clip(RoundedCornerShape(24.dp))
                            .background(Brush.linearGradient(listOf(AccentNeon, AccentPurple))),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.AccountBalanceWallet, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                    Spacer(Modifier.height(14.dp))
                    Text("Welcome to Expense Tracker Pro", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(4.dp))
                    Text("Everything you can do, in one place", color = TextMuted, fontSize = 13.sp)
                }
            }
            itemsIndexed(GuideItems, key = { i, _ -> "g" + i }) { i, g ->
                GuideCard(g, Modifier.entrance(minOf(i, 6) * 60))
            }
            item(key = "done") {
                Box(
                    Modifier.fillMaxWidth().padding(top = 8.dp).height(56.dp).pressable(close).clip(RoundedCornerShape(18.dp))
                        .background(Brush.horizontalGradient(listOf(AccentNeon, AccentPurple))),
                    contentAlignment = Alignment.Center
                ) { Text("Got it", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}


// ==========================================================
// 13. DEBTS (UDHAAR)
// ==========================================================
fun Debt.isOverdue(now: Long): Boolean = !settled && dueTs > 0L && now >= dueTs + DAY_MS

@Composable
fun DebtsButton(active: Boolean, count: Int, onClick: () -> Unit) {
    Box {
        Box(
            Modifier.size(44.dp).pressable(onClick).clip(CircleShape)
                .background(if (active) AccentNeon.copy(0.3f) else SurfaceDark).glassBorder(CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Storefront, "Debts", tint = if (active) Color.White else TextPrimary, modifier = Modifier.size(20.dp)) }
        if (count > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(ExpenseNeon),
                contentAlignment = Alignment.Center
            ) { Text(if (count > 9) "9+" else count.toString(), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun DebtChip(text: String) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(0.22f)).padding(10.dp, 6.dp)) {
        Text(text, color = Color.White.copy(0.9f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun DebtHero(owed: Double, count: Int, shops: Int, overdue: Int) {
    val shape = RoundedCornerShape(32.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFFB45309), Color(0xFFE11D48), Color(0xFF9D174D))))
            .drawBehind { drawCircle(Color.White.copy(0.10f), size.width * 0.45f, Offset(size.width * 0.95f, -size.height * 0.1f)) }
            .glassBorder(shape, 0.3f).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Total you owe", color = Color.White.copy(0.75f), fontSize = 14.sp)
        AnimatedAmount(owed, 38.sp, Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DebtChip(count.toString() + " pending")
            DebtChip(shops.toString() + (if (shops == 1) " shop" else " shops"))
            if (overdue > 0) DebtChip(overdue.toString() + " overdue")
        }
    }
}

class ShopGroup(val name: String, val items: List<Debt>, val total: Double)

fun groupDebts(list: List<Debt>, value: (Debt) -> Double): List<ShopGroup> =
    list.groupBy { it.shop.trim().lowercase() }
        .map { (_, l) ->
            val sorted = l.sortedByDescending { it.timestamp }
            ShopGroup(sorted.first().shop.trim(), sorted, l.sumOf(value))
        }
        .sortedByDescending { it.items.first().timestamp }

@Composable
fun ShopGroupRow(g: ShopGroup, now: Long, settled: Boolean, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val late = !settled && g.items.any { it.isOverdue(now) }
    val tint = if (settled) IncomeNeon else if (late) ExpenseNeon else Amber
    val n = g.items.size
    val sub = n.toString() + (if (n == 1) " entry" else " entries") + (if (late) " • Overdue" else "")
    Row(
        modifier.fillMaxWidth().pressable(onToggle).clip(shape)
            .background(Brush.horizontalGradient(listOf(tint.copy(0.12f), SurfaceDark, SurfaceDark)))
            .glassBorder(shape, 0.10f).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(tint.copy(0.34f), tint.copy(0.12f)))),
            contentAlignment = Alignment.Center
        ) { Icon(if (settled) Icons.Rounded.CheckCircle else Icons.Rounded.Storefront, null, tint = tint) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(g.name, color = if (settled) TextMuted else TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(sub, color = if (late) ExpenseNeon else TextMuted, fontSize = 11.sp, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Text(fmtAmt(g.total, LocalPrivacy.current), color = if (settled) TextMuted else TextPrimary, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1)
        Spacer(Modifier.width(4.dp))
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = TextMuted)
    }
}

@Composable
fun DebtsScreen(debts: List<Debt>, state: LazyListState, onOpen: (Debt) -> Unit) {
    val now = System.currentTimeMillis()
    val pending = remember(debts) { debts.filter { !it.settled } }
    val cleared = remember(debts) { debts.filter { it.settled } }
    val owed = remember(pending) { pending.sumOf { it.remaining } }
    val pendingGroups = remember(pending) { groupDebts(pending) { it.remaining } }
    val clearedGroups = remember(cleared) { groupDebts(cleared) { it.amount } }
    val overdueCount = pending.count { it.isOverdue(now) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    val toggle: (String) -> Unit = { k -> expanded = if (k in expanded) expanded - k else expanded + k }

    LazyColumn(
        state = state, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "debt_hero") { DebtHero(owed, pending.size, pendingGroups.size, overdueCount) }
        if (debts.isEmpty()) {
            item(key = "debt_empty") { EmptyState("No debts", "Tap + when you take something on credit") }
        } else {
            if (pendingGroups.isNotEmpty()) {
                item(key = "debt_pending_title") { SectionTitle("Pending", pendingGroups.size.toString() + (if (pendingGroups.size == 1) " shop" else " shops") + " • newest first") }
                pendingGroups.forEach { g ->
                    val k = "p:" + g.name.lowercase()
                    item(key = "dg_" + k) { ShopGroupRow(g, now, false, k in expanded, { toggle(k) }, Modifier.animateItem()) }
                    if (k in expanded) {
                        items(g.items, key = { "debt_" + it.id }) { DebtRow(it, now, onOpen, Modifier.animateItem()) }
                    }
                }
            }
            if (clearedGroups.isNotEmpty()) {
                item(key = "debt_cleared_title") { SectionTitle("Paid back", clearedGroups.size.toString() + (if (clearedGroups.size == 1) " shop" else " shops") + " • newest first") }
                clearedGroups.forEach { g ->
                    val k = "c:" + g.name.lowercase()
                    item(key = "dg_" + k) { ShopGroupRow(g, now, true, k in expanded, { toggle(k) }, Modifier.animateItem()) }
                    if (k in expanded) {
                        items(g.items, key = { "debt_" + it.id }) { DebtRow(it, now, onOpen, Modifier.animateItem()) }
                    }
                }
            }
        }
    }
}

@Composable
fun DebtRow(d: Debt, now: Long, onOpen: (Debt) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val late = d.isOverdue(now)
    val tint = if (d.settled) IncomeNeon else if (late) ExpenseNeon else Amber
    val whenText = remember(d.timestamp) { dateTimeFmt.format(Date(d.timestamp)) }
    val sub = (if (d.reason.isBlank()) "No reason" else d.reason) + " • " + whenText
    Column(
        modifier.fillMaxWidth().pressable { onOpen(d) }.clip(shape)
            .background(Brush.horizontalGradient(listOf(tint.copy(0.12f), SurfaceDark, SurfaceDark)))
            .glassBorder(shape, 0.10f).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(listOf(tint.copy(0.34f), tint.copy(0.12f)))),
                contentAlignment = Alignment.Center
            ) { Icon(if (d.settled) Icons.Rounded.CheckCircle else Icons.Rounded.Storefront, null, tint = tint) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.shop, color = if (d.settled) TextMuted else TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(sub, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val hide = LocalPrivacy.current
                Text(
                    fmtAmt(if (d.settled) d.amount else d.remaining, hide),
                    color = if (d.settled) TextMuted else TextPrimary, fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1
                )
                if (!d.settled && d.paid > 0.0) Text("of " + fmtAmt(d.amount, hide), color = TextMuted, fontSize = 11.sp)
                if (late) Text("Overdue", color = ExpenseNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                else if (!d.settled && d.dueTs > 0L) Text("Due " + dayLabel(d.dueTs, dayStart(now)), color = Amber, fontSize = 11.sp)
            }
        }
        if (!d.settled && d.paid > 0.0 && d.amount > 0.0) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(SurfaceElevated)) {
                Box(Modifier.fillMaxWidth((d.paid / d.amount).toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(IncomeNeon))
            }
        }
    }
}

@Composable
fun DebtSheet(
    editing: Debt?, shops: List<String>, onDismiss: () -> Unit,
    onSave: (Debt) -> Unit, onDelete: (Debt) -> Unit
) {
    var shop by remember { mutableStateOf(editing?.shop ?: "") }
    var amtStr by remember { mutableStateOf(editing?.let { trimAmount(it.amount) } ?: "") }
    var reason by remember { mutableStateOf(editing?.reason ?: "") }
    var ts by remember { mutableStateOf(editing?.timestamp ?: System.currentTimeMillis()) }
    var dueTs by remember { mutableStateOf(editing?.dueTs ?: 0L) }
    var payments by remember { mutableStateOf(editing?.payments ?: emptyList()) }
    var payStr by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showDue by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    val today = dayStart(System.currentTimeMillis())
    val amount = amtStr.toDoubleOrNull()
    val valid = shop.isNotBlank() && amount != null && amount > 0.0
    val badShop = attempted && shop.isBlank()
    val badAmount = attempted && (amount == null || amount <= 0.0)
    val paid = payments.sumOf { it.amount }
    val remaining = ((amount ?: 0.0) - paid).coerceAtLeast(0.0)

    fun build(p: List<DebtPayment>) = Debt(
        id = editing?.id ?: UUID.randomUUID().toString(), shop = shop.trim(), amount = amount ?: 0.0,
        reason = reason.trim(), timestamp = ts, dueTs = dueTs, payments = p
    )

    val addPayment: (Double) -> Unit = { a ->
        if (!valid) attempted = true
        else {
            val pay = minOf(a, remaining)
            if (pay > 0.0) {
                val np = payments + DebtPayment(pay, System.currentTimeMillis())
                payments = np
                payStr = ""
                onSave(build(np))
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = SurfaceDark, scrimColor = Color.Black.copy(0.6f)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (editing == null) "New debt" else "Debt details", fontSize = 22.sp, fontWeight = FontWeight.Black, color = TextPrimary)
                if (editing != null) {
                    Box(
                        Modifier.pressable { onDelete(editing); close() }.clip(RoundedCornerShape(12.dp))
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
                value = shop, onValueChange = { if (it.length <= 40) shop = it },
                label = { Text("Shop / person") }, singleLine = true, isError = badShop,
                supportingText = if (badShop) ({ Text("Enter where you took it from") }) else null,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = fieldColors()
            )
            val suggestions = shops.filter {
                val a = it.lowercase()
                val b = shop.trim().lowercase()
                a != b && a.contains(b)
            }.take(8)
            if (suggestions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions, key = { it }) { s ->
                        Row(
                            Modifier.pressable { shop = s }.clip(RoundedCornerShape(14.dp)).background(SurfaceElevated)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp)).padding(12.dp, 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Storefront, null, tint = Amber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = amtStr,
                onValueChange = { s -> val c = s.replace(',', '.'); if (amountRegex.matches(c)) amtStr = c },
                label = { Text("Amount owed") },
                prefix = { Text("₹ ", color = TextMuted, fontSize = 24.sp, fontWeight = FontWeight.Bold) },
                textStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Black, color = TextPrimary),
                isError = badAmount,
                supportingText = if (badAmount) ({ Text("Enter an amount greater than 0") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp), colors = fieldColors()
            )
            OutlinedTextField(
                value = reason, onValueChange = { if (it.length <= 80) reason = it },
                label = { Text("What was it for?") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = fieldColors()
            )

            Text("Taken on", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            DateChip(Icons.Rounded.CalendarToday, dayLabel(dayStart(ts), today), Modifier.fillMaxWidth()) { showDate = true }

            Text("Pay by (optional)", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DateChip(Icons.Rounded.Event, if (dueTs > 0L) dayLabel(dueTs, today) else "No due date", Modifier.weight(1f)) { showDue = true }
                if (dueTs > 0L) {
                    Box(
                        Modifier.pressable { dueTs = 0L }.clip(RoundedCornerShape(16.dp))
                            .background(ExpenseNeon.copy(0.15f)).padding(14.dp, 15.dp)
                    ) { Text("Clear", color = ExpenseNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                }
            }

            if (editing != null) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Paid back", color = TextMuted, fontSize = 12.sp)
                            Text(formatAmount(paid), color = IncomeNeon, fontSize = 18.sp, fontWeight = FontWeight.Black)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Remaining", color = TextMuted, fontSize = 12.sp)
                            Text(formatAmount(remaining), color = if (remaining <= 0.005) IncomeNeon else Amber, fontSize = 18.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    if (payments.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        payments.sortedByDescending { it.timestamp }.forEach { p ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(dateTimeFmt.format(Date(p.timestamp)), color = TextMuted, fontSize = 12.sp)
                                Text("+" + formatAmount(p.amount), color = IncomeNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (remaining > 0.005) {
                        OutlinedTextField(
                            value = payStr,
                            onValueChange = { s -> val c = s.replace(',', '.'); if (amountRegex.matches(c)) payStr = c },
                            label = { Text("Payment amount") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp), colors = fieldColors()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier.weight(1f).pressable { addPayment(payStr.toDoubleOrNull() ?: 0.0) }
                                    .clip(RoundedCornerShape(14.dp)).background(AccentNeon.copy(0.2f)).padding(vertical = 13.dp),
                                contentAlignment = Alignment.Center
                            ) { Text("Add payment", color = AccentNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                            Box(
                                Modifier.weight(1f).pressable { addPayment(remaining) }
                                    .clip(RoundedCornerShape(14.dp)).background(IncomeNeon.copy(0.2f)).padding(vertical = 13.dp),
                                contentAlignment = Alignment.Center
                            ) { Text("Paid in full", color = IncomeNeon, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        }
                    } else {
                        Text("Fully paid ✓", color = IncomeNeon, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Box(
                Modifier.fillMaxWidth().height(56.dp)
                    .pressable { if (!valid) attempted = true else { onSave(build(payments)); close() } }
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(Amber, Color(0xFFE11D48)))),
                contentAlignment = Alignment.Center
            ) { Text(if (editing == null) "Save debt" else "Update debt", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }

    if (showDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = localToUtcDay(ts))
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = { st.selectedDateMillis?.let { ts = mergeDate(ts, it) }; showDate = false }) {
                    Text("OK", color = AccentNeon, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel", color = TextMuted) } }
        ) { DatePicker(state = st) }
    }
    if (showDue) {
        val st = rememberDatePickerState(initialSelectedDateMillis = localToUtcDay(if (dueTs > 0L) dueTs else System.currentTimeMillis()))
        DatePickerDialog(
            onDismissRequest = { showDue = false },
            confirmButton = {
                TextButton(onClick = { st.selectedDateMillis?.let { dueTs = dayStart(mergeDate(System.currentTimeMillis(), it)) }; showDue = false }) {
                    Text("OK", color = AccentNeon, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showDue = false }) { Text("Cancel", color = TextMuted) } }
        ) { DatePicker(state = st) }
    }
}
