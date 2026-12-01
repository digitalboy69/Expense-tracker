@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.spendflow.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

// ==========================================================
// 1. THEME
// ==========================================================
val BgOLED = Color(0xFF030303)
val SurfaceDark = Color(0xFF111114)
val SurfaceElevated = Color(0xFF1B1B20)
val GlassBorder = Color.White.copy(alpha = 0.09f)
val BorderSubtle = Color.White.copy(alpha = 0.08f)
val TextPrimary = Color(0xFFF8FAFC)
val TextMuted = Color(0xFF8B929D)
val AccentNeon = Color(0xFF6366F1)
val AccentPurple = Color(0xFFA855F7)
val IncomeNeon = Color(0xFF10B981)
val ExpenseNeon = Color(0xFFF43F5E)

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
    surfaceVariant = SurfaceElevated, onSurfaceVariant = TextMuted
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
    val timestamp: Long = System.currentTimeMillis()
)

sealed interface ListEntry { val key: String }
data class DayHeader(val label: String, val net: Double, override val key: String) : ListEntry
data class TxEntry(val tx: ExpenseTx) : ListEntry { override val key: String get() = tx.id }

class CatSlice(val id: String, val cat: Category?, val amount: Double)
class DayBar(val label: String, val amount: Double)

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

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("spendflow_v2_db", Context.MODE_PRIVATE)
        prefs = p
        viewModelScope.launch(Dispatchers.IO) {
            val cats = runCatching { readCategories(p) }.getOrElse { defaultCategories() }
            val txs = runCatching { readTransactions(p) }.getOrElse { emptyList() }
            _categories.update { cur -> (cats + cur).distinctBy { it.id } }
            _transactions.update { cur -> (cur + txs).distinctBy { it.id }.sortedByDescending { it.timestamp } }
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
                ExpenseTx(
                    o.getString("id"), o.getString("title"), o.getDouble("amount"),
                    TxType.valueOf(o.getString("type")), o.getString("categoryId"), o.getLong("timestamp")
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
                    arr.put(JSONObject().put("id", t.id).put("title", t.title).put("amount", t.amount)
                        .put("type", t.type.name).put("categoryId", t.categoryId).put("timestamp", t.timestamp))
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

    fun addCategory(cat: Category) {
        _categories.update { it + cat }
        persistCategories()
    }
}

// ==========================================================
// 4. UTILITIES
// ==========================================================
private val inFormat: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 }
private val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
private val dayFmt = SimpleDateFormat("EEE, dd MMM", Locale.getDefault())
private val dowFmt = SimpleDateFormat("EEE", Locale.getDefault())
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

fun startOf(filter: TimeFilter): Long {
    if (filter == TimeFilter.ALL) return 0L
    val c = midnight(Calendar.getInstance())
    when (filter) {
        TimeFilter.WEEK -> c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek)
        TimeFilter.MONTH -> c.set(Calendar.DAY_OF_MONTH, 1)
        TimeFilter.YEAR -> c.set(Calendar.DAY_OF_YEAR, 1)
        else -> {}
    }
    return c.timeInMillis
}

fun dayLabel(d: Long, today: Long): String {
    if (d == today) return "Today"
    val c = Calendar.getInstance()
    c.timeInMillis = today
    c.add(Calendar.DAY_OF_MONTH, -1)
    if (d == c.timeInMillis) return "Yesterday"
    return dayFmt.format(Date(d))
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

fun weekBars(all: List<ExpenseTx>): List<DayBar> {
    val c = midnight(Calendar.getInstance())
    c.add(Calendar.DAY_OF_MONTH, -6)
    val starts = ArrayList<Long>()
    repeat(7) { starts.add(c.timeInMillis); c.add(Calendar.DAY_OF_MONTH, 1) }
    val ends = starts.drop(1) + c.timeInMillis
    return (0 until 7).map { i ->
        DayBar(
            dowFmt.format(Date(starts[i])).take(3),
            all.filter { it.type == TxType.EXPENSE && it.timestamp >= starts[i] && it.timestamp < ends[i] }.sumOf { it.amount }
        )
    }
}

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

// ==========================================================
// 5. ENTRY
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

    var tab by rememberSaveable { mutableStateOf(0) }
    var filterName by rememberSaveable { mutableStateOf(TimeFilter.MONTH.name) }
    val timeFilter = TimeFilter.valueOf(filterName)
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ExpenseTx?>(null) }

    val homeState = rememberLazyListState()
    val statsState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val catMap = remember(categories) { categories.associateBy { it.id } }
    val filtered = remember(txs, timeFilter) {
        val s = startOf(timeFilter)
        txs.filter { it.timestamp >= s }
    }

    val deleteWithUndo: (ExpenseTx) -> Unit = { tx ->
        vm.deleteTransaction(tx.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Record deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.upsertTransaction(tx)
        }
    }

    Scaffold(
        containerColor = BgOLED,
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
                Header()
                FilterRow(timeFilter) { filterName = it.name }
                Spacer(Modifier.height(14.dp))
                Crossfade(targetState = tab, modifier = Modifier.weight(1f), animationSpec = tween(220), label = "tab") { t ->
                    if (t == 0) HomeScreen(filtered, catMap, timeFilter.label, homeState, { editing = it }, deleteWithUndo)
                    else AnalyticsScreen(filtered, txs, catMap, statsState)
                }
            }
            FloatingNav(tab, { tab = it }, { editing = null; showAdd = true }, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (showAdd || editing != null) {
        AddTxSheet(
            categories = categories, editing = editing,
            onDismiss = { showAdd = false; editing = null },
            onSave = vm::upsertTransaction, onDelete = deleteWithUndo, onAddCategory = vm::addCategory
        )
    }
}

// ==========================================================
// 6. HEADER + FILTERS
// ==========================================================
@Composable
fun Header() {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Good night"
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(24.dp, 14.dp, 24.dp, 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(greeting, color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text("SpendFlow", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(AccentNeon, AccentPurple))),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.AccountBalanceWallet, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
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
// 7. HOME
// ==========================================================
@Composable
fun HomeScreen(
    txs: List<ExpenseTx>, catMap: Map<String, Category>, period: String, state: LazyListState,
    onEdit: (ExpenseTx) -> Unit, onDelete: (ExpenseTx) -> Unit
) {
    val income = remember(txs) { txs.filter { it.type == TxType.INCOME }.sumOf { it.amount } }
    val expense = remember(txs) { txs.filter { it.type == TxType.EXPENSE }.sumOf { it.amount } }
    val entries = remember(txs) { buildEntries(txs) }

    LazyColumn(
        state = state, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "hero") { HeroCard(income - expense, income, expense, period) }
        item(key = "title") {
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Activity", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(txs.size.toString() + " records", color = TextMuted, fontSize = 12.sp)
            }
        }
        if (entries.isEmpty()) {
            item(key = "empty") { EmptyState("Nothing here yet", "Tap + to add your first record") }
        } else {
            items(entries, key = { it.key }, contentType = { if (it is DayHeader) 0 else 1 }) { entry ->
                when (entry) {
                    is DayHeader -> DayHeaderRow(entry, Modifier.animateItem())
                    is TxEntry -> TxRow(entry.tx, catMap[entry.tx.categoryId], onEdit, onDelete, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
fun AnimatedAmount(value: Double, fontSize: TextUnit, color: Color) {
    val shown by animateFloatAsState(value.toFloat(), tween(700, easing = FastOutSlowInEasing), label = "amt")
    val text = if (abs(shown - value.toFloat()) < 0.5f) value else shown.toDouble()
    Text(formatAmount(text), color = color, fontSize = fontSize, fontWeight = FontWeight.Black, maxLines = 1)
}

@Composable
fun HeroCard(balance: Double, income: Double, expense: Double, period: String) {
    val shape = RoundedCornerShape(32.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF4338CA), Color(0xFF7C3AED), Color(0xFFC026D3))))
            .drawBehind {
                drawCircle(Color.White.copy(0.10f), size.width * 0.45f, Offset(size.width * 0.95f, -size.height * 0.1f))
                drawCircle(Color.White.copy(0.06f), size.width * 0.35f, Offset(size.width * 0.05f, size.height * 1.1f))
            }
            .border(1.dp, Color.White.copy(0.18f), shape).padding(24.dp),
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
            Text(formatAmount(amt), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun DayHeaderRow(h: DayHeader, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(h.label.uppercase(), color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text((if (h.net > 0) "+" else "") + formatAmount(h.net), color = if (h.net > 0) IncomeNeon else TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TxRow(tx: ExpenseTx, cat: Category?, onEdit: (ExpenseTx) -> Unit, onDelete: (ExpenseTx) -> Unit, modifier: Modifier = Modifier) {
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
                .clip(shape).background(SurfaceDark).border(1.dp, BorderSubtle, shape).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(listOf(tint.copy(0.30f), tint.copy(0.12f)))),
                contentAlignment = Alignment.Center
            ) { Icon(CategoryIcons[cat?.iconKey] ?: Icons.Rounded.Category, null, tint = tint) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tx.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((cat?.name ?: "Unknown") + " • " + formatTime(tx.timestamp), color = TextMuted, fontSize = 12.sp)
            }
            Text(
                (if (tx.type == TxType.INCOME) "+" else "-") + formatAmount(tx.amount),
                color = if (tx.type == TxType.INCOME) IncomeNeon else TextPrimary,
                fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1
            )
        }
    }
}

@Composable
fun EmptyState(title: String, sub: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(SurfaceDark).border(1.dp, BorderSubtle, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ReceiptLong, null, tint = TextMuted, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(sub, color = TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

// ==========================================================
// 8. INSIGHTS
// ==========================================================
@Composable
fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(26.dp)).background(SurfaceDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(26.dp)).padding(padding),
        content = content
    )
}

@Composable
fun StatCard(modifier: Modifier, label: String, value: String, accent: Color) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(SurfaceDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp)).padding(14.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.height(10.dp))
        Text(value, color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = TextMuted, fontSize = 11.sp)
    }
}

@Composable
fun AnalyticsScreen(txs: List<ExpenseTx>, allTxs: List<ExpenseTx>, catMap: Map<String, Category>, state: LazyListState) {
    val expenses = remember(txs) { txs.filter { it.type == TxType.EXPENSE } }
    val total = remember(expenses) { expenses.sumOf { it.amount } }
    val income = remember(txs) { txs.filter { it.type == TxType.INCOME }.sumOf { it.amount } }
    val slices = remember(expenses, catMap) {
        expenses.groupBy { it.categoryId }
            .map { (id, l) -> CatSlice(id, catMap[id], l.sumOf { it.amount }) }
            .sortedByDescending { it.amount }
    }
    val bars = remember(allTxs) { weekBars(allTxs) }
    val largest = remember(expenses) { expenses.maxOfOrNull { it.amount } ?: 0.0 }
    val savings = if (income > 0) (((income - total) / income) * 100).toInt().toString() + "%" else "—"

    LazyColumn(
        state = state, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "donut") { DonutCard(slices, total) }
        item(key = "stats") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(Modifier.weight(1f), "Records", txs.size.toString(), AccentNeon)
                StatCard(Modifier.weight(1f), "Largest", formatAmount(largest), ExpenseNeon)
                StatCard(Modifier.weight(1f), "Saved", savings, IncomeNeon)
            }
        }
        item(key = "week") { WeekChart(bars) }
        item(key = "cats_title") {
            Text("Top categories", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        }
        if (slices.isEmpty()) item(key = "cats_empty") { EmptyState("No spending yet", "Expenses will show up here") }
        else items(slices, key = { "cat_" + it.id }) { CategoryRow(it, total) }
    }
}

@Composable
fun DonutCard(slices: List<CatSlice>, total: Double) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(total, slices.size) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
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
fun WeekChart(bars: List<DayBar>) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(bars) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
    }
    val maxV = remember(bars) { (bars.maxOfOrNull { it.amount } ?: 0.0).coerceAtLeast(1.0) }
    val weekTotal = remember(bars) { bars.sumOf { it.amount } }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Last 7 days", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(formatAmount(weekTotal), color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val n = bars.size
            val slot = size.width / n
            val bw = slot * 0.46f
            val minH = 6.dp.toPx()
            bars.forEachIndexed { i, b ->
                val h = ((b.amount / maxV).toFloat() * size.height * progress.value).coerceAtLeast(minH)
                val x = slot * i + (slot - bw) / 2f
                val top = size.height - h
                val brush: Brush = when {
                    i == n - 1 -> Brush.verticalGradient(listOf(AccentPurple, AccentNeon), startY = top, endY = size.height)
                    b.amount > 0 -> SolidColor(Color.White.copy(0.20f))
                    else -> SolidColor(Color.White.copy(0.06f))
                }
                drawRoundRect(brush = brush, topLeft = Offset(x, top), size = Size(bw, h), cornerRadius = CornerRadius(bw / 2f, bw / 2f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            bars.forEach { Text(it.label, Modifier.weight(1f), color = TextMuted, fontSize = 10.sp, textAlign = TextAlign.Center) }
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
                Text((pct * 100).toInt().toString() + "% of spending", color = TextMuted, fontSize = 12.sp)
            }
            Text(formatAmount(slice.amount), color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 15.sp)
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(SurfaceElevated)) {
            Box(Modifier.fillMaxWidth(anim.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(tint))
        }
    }
}

// ==========================================================
// 9. FLOATING NAV
// ==========================================================
@Composable
fun FloatingNav(selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 28.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(33.dp))
                .background(Color(0xEB121216)).border(1.dp, GlassBorder, RoundedCornerShape(33.dp))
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
                    drawCircle(Brush.radialGradient(listOf(AccentNeon.copy(0.45f), Color.Transparent)), radius = size.minDimension * 0.95f)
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
    Row(
        Modifier.pressable { onSelect(id) }.clip(RoundedCornerShape(20.dp)).background(pill).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        AnimatedVisibility(visible = sel) {
            Text(label, color = tint, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

// ==========================================================
// 10. SHEETS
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
fun AddTxSheet(
    categories: List<Category>, editing: ExpenseTx?, onDismiss: () -> Unit,
    onSave: (ExpenseTx) -> Unit, onDelete: (ExpenseTx) -> Unit, onAddCategory: (Category) -> Unit
) {
    var type by remember { mutableStateOf(editing?.type ?: TxType.EXPENSE) }
    var amtStr by remember { mutableStateOf(editing?.let { trimAmount(it.amount) } ?: "") }
    var title by remember { mutableStateOf(editing?.title ?: "") }
    var catId by remember { mutableStateOf(editing?.categoryId ?: "") }
    var attempted by remember { mutableStateOf(false) }
    var showCatSheet by remember { mutableStateOf(false) }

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
                    amount = amount, type = type, categoryId = effectiveCat.id,
                    timestamp = editing?.timestamp ?: System.currentTimeMillis()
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
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                    focusedBorderColor = AccentNeon, unfocusedBorderColor = Color.White.copy(0.14f),
                    focusedContainerColor = SurfaceDark, unfocusedContainerColor = SurfaceDark,
                    cursorColor = AccentNeon, focusedLabelColor = AccentNeon, unfocusedLabelColor = TextMuted
                )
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
