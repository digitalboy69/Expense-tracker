package com.spendflow.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

// ==========================================
// 1. MAGNETIC THEME & COLORS (OLED Pro)
// ==========================================
val BgOLED = Color(0xFF030303)
val SurfaceDark = Color(0xFF111111)
val SurfaceElevated = Color(0xFF1E1E1E)
val BorderSubtle = Color(0xFFFFFFFF).copy(alpha = 0.08f)
val TextPrimary = Color(0xFFF8FAFC)
val TextMuted = Color(0xFF8B929D)

val AccentNeon = Color(0xFF4F46E5)
val AccentPurple = Color(0xFF9333EA)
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

// ==========================================
// 2. CORE MODELS
// ==========================================
enum class TxType { EXPENSE, INCOME }
enum class TimeFilter(val label: String) { TODAY("Today"), WEEK("This Week"), MONTH("This Month"), YEAR("This Year"), ALL("All Time") }

data class Category(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val iconKey: String,
    val color: Long // ARGB
)

data class ExpenseTx(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amount: Double,
    val type: TxType,
    val categoryId: String,
    val timestamp: Long = System.currentTimeMillis()
)

// ==========================================
// 3. SECURE ASYNC VIEWMODEL (Zero Lag)
// ==========================================
class SpendViewModel : ViewModel() {
    private val PREFS = "spendflow_v2_db"
    private var appContext: Context? = null

    private val _transactions = MutableStateFlow<List<ExpenseTx>>(emptyList())
    val transactions: StateFlow<List<ExpenseTx>> = _transactions

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            viewModelScope.launch(Dispatchers.IO) {
                loadCategories()
                loadTransactions()
            }
        }
    }

    private fun loadCategories() {
        val prefs = appContext!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("categories", null)
        val list = mutableListOf<Category>()
        if (raw == null) {
            list.addAll(listOf(
                Category(name = "Food", iconKey = "Food", color = CategoryColors[1].value.toLong()),
                Category(name = "Transport", iconKey = "Transport", color = CategoryColors[4].value.toLong()),
                Category(name = "Salary", iconKey = "Salary", color = CategoryColors[3].value.toLong())
            ))
            saveCategories(list)
        } else {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(Category(obj.getString("id"), obj.getString("name"), obj.getString("iconKey"), obj.getLong("color")))
            }
        }
        _categories.value = list
    }

    private fun saveCategories(list: List<Category>) {
        _categories.value = list
        viewModelScope.launch(Dispatchers.IO) {
            val arr = JSONArray()
            list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("iconKey", it.iconKey).put("color", it.color)) }
            appContext!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("categories", arr.toString()).apply()
        }
    }

    fun addCategory(cat: Category) = saveCategories(_categories.value + cat)

    private fun loadTransactions() {
        val raw = appContext!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("txs", null) ?: return
        val list = mutableListOf<ExpenseTx>()
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(ExpenseTx(obj.getString("id"), obj.getString("title"), obj.getDouble("amount"), TxType.valueOf(obj.getString("type")), obj.getString("categoryId"), obj.getLong("timestamp")))
        }
        _transactions.value = list.sortedByDescending { it.timestamp }
    }

    fun saveTransaction(tx: ExpenseTx) {
        val updated = listOf(tx) + _transactions.value
        _transactions.value = updated
        persistTransactions(updated)
    }

    fun deleteTransaction(id: String) {
        val updated = _transactions.value.filterNot { it.id == id }
        _transactions.value = updated
        persistTransactions(updated)
    }

    private fun persistTransactions(list: List<ExpenseTx>) {
        viewModelScope.launch(Dispatchers.IO) {
            val arr = JSONArray()
            list.forEach { arr.put(JSONObject().put("id", it.id).put("title", it.title).put("amount", it.amount).put("type", it.type.name).put("categoryId", it.categoryId).put("timestamp", it.timestamp)) }
            appContext!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("txs", arr.toString()).apply()
        }
    }
}

// ==========================================
// 4. MAIN ACTIVITY & ENTRY
// ==========================================
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = BgOLED, surface = SurfaceDark)) {
                SpendFlowApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpendFlowApp(vm: SpendViewModel = viewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.init(context) }

    val txs by vm.transactions.collectAsState()
    val categories by vm.categories.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var timeFilter by remember { mutableStateOf(TimeFilter.MONTH) }
    var showAddSheet by remember { mutableStateOf(false) }

    val filteredTxs by remember(txs, timeFilter) {
        derivedStateOf {
            val cal = Calendar.getInstance()
            val now = cal.timeInMillis
            when (timeFilter) {
                TimeFilter.TODAY -> cal.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
                TimeFilter.WEEK -> cal.apply { set(Calendar.DAY_OF_WEEK, firstDayOfWeek) }.timeInMillis
                TimeFilter.MONTH -> cal.apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
                TimeFilter.YEAR -> cal.apply { set(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                TimeFilter.ALL -> 0L
            }.let { start -> txs.filter { it.timestamp >= start } }
        }
    }

    Scaffold(
        containerColor = BgOLED,
        bottomBar = { AppBottomNav(selectedTab) { selectedTab = it } },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = AccentNeon,
                contentColor = Color.White,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.size(64.dp)
            ) { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(32.dp)) }
        },
        floatingActionButtonPosition = FabPosition.Center
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(24.dp, 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("SpendFlow", fontSize = 26.sp, fontWeight = FontWeight.Black, color = TextPrimary)
                    Text("Pro Analytics", fontSize = 13.sp, color = AccentNeon, fontWeight = FontWeight.Bold)
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 24.dp)
            ) {
                items(TimeFilter.entries) { filter ->
                    val selected = timeFilter == filter
                    val bg by animateColorAsState(if (selected) AccentNeon else SurfaceDark)
                    val tc by animateColorAsState(if (selected) Color.White else TextMuted)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { timeFilter = filter }
                            .padding(16.dp, 10.dp)
                    ) {
                        Text(filter.label, color = tc, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Crossfade(targetState = selectedTab, label = "TabSwitch") { tab ->
                if (tab == 0) HomeScreen(filteredTxs, categories, vm::deleteTransaction)
                else AnalyticsScreen(filteredTxs, categories)
            }
        }
    }

    if (showAddSheet) {
        AddTxSheet(categories, onDismiss = { showAddSheet = false }, onSave = vm::saveTransaction, onAddCategory = vm::addCategory)
    }
}

// ==========================================
// 5. HOME SCREEN (Fluid Lists)
// ==========================================
@Composable
fun HomeScreen(txs: List<ExpenseTx>, categories: List<Category>, onDelete: (String) -> Unit) {
    val totalIn = remember(txs) { txs.filter { it.type == TxType.INCOME }.sumOf { it.amount } }
    val totalOut = remember(txs) { txs.filter { it.type == TxType.EXPENSE }.sumOf { it.amount } }
    val balance = totalIn - totalOut

    LazyColumn(contentPadding = PaddingValues(24.dp, 8.dp, 24.dp, 100.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Box(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(AccentNeon, AccentPurple)))
                    .padding(24.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column {
                        Text("Total Balance", color = Color.White.copy(0.7f), fontSize = 14.sp)
                        Text(formatAmount(balance), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        PillCard(Modifier.weight(1f), "In", totalIn, IncomeNeon, Icons.Rounded.SouthWest)
                        PillCard(Modifier.weight(1f), "Out", totalOut, ExpenseNeon, Icons.Rounded.NorthEast)
                    }
                }
            }
        }

        item { Text("Transactions", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }

        if (txs.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text("No transactions in this period.", color = TextMuted)
                }
            }
        } else {
            items(txs, key = { it.id }) { tx ->
                val cat = categories.find { it.id == tx.categoryId }
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(SurfaceDark).border(1.dp, BorderSubtle, RoundedCornerShape(20.dp))
                        .clickable { onDelete(tx.id) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape).background((cat?.color?.let { Color(it.toULong()) } ?: Color.Gray).copy(0.15f)), contentAlignment = Alignment.Center) {
                        Icon(CategoryIcons[cat?.iconKey] ?: Icons.Rounded.Category, null, tint = cat?.color?.let { Color(it.toULong()) } ?: Color.White)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tx.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${cat?.name ?: "Unknown"} • ${formatTime(tx.timestamp)}", color = TextMuted, fontSize = 12.sp)
                    }
                    Text(
                        (if(tx.type == TxType.INCOME) "+" else "-") + formatAmount(tx.amount), 
                        color = if(tx.type == TxType.INCOME) IncomeNeon else TextPrimary, 
                        fontWeight = FontWeight.Black, 
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
fun PillCard(modifier: Modifier, label: String, amt: Double, color: Color, icon: ImageVector) {
    Row(modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(0.2f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, color = Color.White.copy(0.6f), fontSize = 11.sp)
            Text(formatAmount(amt), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
        }
    }
}

// ==========================================
// 6. ANALYTICS SCREEN (Animated Donut)
// ==========================================
@Composable
fun AnalyticsScreen(txs: List<ExpenseTx>, categories: List<Category>) {
    val expenses = txs.filter { it.type == TxType.EXPENSE }
    val total = expenses.sumOf { it.amount }
    val grouped = expenses.groupBy { it.categoryId }.mapValues { it.value.sumOf { tx -> tx.amount } }.toList().sortedByDescending { it.second }

    LazyColumn(contentPadding = PaddingValues(24.dp, 8.dp, 24.dp, 100.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(SurfaceDark).border(1.dp, BorderSubtle, RoundedCornerShape(28.dp)).padding(32.dp), contentAlignment = Alignment.Center) {
                var animTrigger by remember { mutableStateOf(false) }
                LaunchedEffect(grouped) { animTrigger = false; kotlinx.coroutines.delay(50); animTrigger = true }
                val animSweep by animateFloatAsState(if (animTrigger) 360f else 0f, tween(1200, easing = FastOutSlowInEasing), label = "chart")

                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(220.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val strW = 40.dp.toPx()
                        if (total == 0.0) drawArc(SurfaceElevated, 0f, animSweep, false, style = Stroke(strW, cap = StrokeCap.Round))
                        else {
                            var start = -90f
                            grouped.forEach { (cId, amt) ->
                                val sweep = (amt / total * animSweep).toFloat()
                                val cColor = categories.find { it.id == cId }?.color?.let { Color(it.toULong()) } ?: Color.Gray
                                drawArc(cColor, start, sweep - 2f.coerceAtMost(sweep), false, style = Stroke(strW, cap = StrokeCap.Round))
                                start += sweep
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Spent", color = TextMuted, fontSize = 14.sp)
                        Text(formatAmount(total), color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 24.sp)
                    }
                }
            }
        }
        
        item { Text("Top Categories", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp)) }

        items(grouped) { (cId, amt) ->
            val cat = categories.find { it.id == cId }
            val cColor = cat?.color?.let { Color(it.toULong()) } ?: Color.Gray
            val pct = if (total > 0) (amt / total).toFloat() else 0f
            val animPct by animateFloatAsState(pct, tween(1000), label = "bar")
            
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceDark).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(CategoryIcons[cat?.iconKey] ?: Icons.Rounded.Category, null, tint = cColor, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(cat?.name ?: "Unknown", color = TextPrimary, fontWeight = FontWeight.Bold)
                    }
                    Text("${formatAmount(amt)} (${(pct*100).toInt()}%)", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(animPct, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = cColor, trackColor = SurfaceElevated)
            }
        }
    }
}

// ==========================================
// 7. BOTTOM NAVIGATION (Floating & Glass)
// ==========================================
@Composable
fun AppBottomNav(selected: Int, onSelect: (Int) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 24.dp).clip(RoundedCornerShape(30.dp)).background(SurfaceDark.copy(0.9f)).border(1.dp, BorderSubtle, RoundedCornerShape(30.dp))) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            NavBtn(0, selected, Icons.Rounded.Home, onSelect)
            Spacer(Modifier.width(50.dp))
            NavBtn(1, selected, Icons.Rounded.PieChart, onSelect)
        }
    }
}

@Composable
fun NavBtn(id: Int, selected: Int, icon: ImageVector, onSelect: (Int) -> Unit) {
    val isSel = id == selected
    val color by animateColorAsState(if (isSel) AccentNeon else TextMuted)
    IconButton(onClick = { onSelect(id) }, modifier = Modifier.size(48.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size(if(isSel) 28.dp else 24.dp))
    }
}

// ==========================================
// 8. ADD TRANSACTION & CATEGORY SHEETS
// ==========================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTxSheet(categories: List<Category>, onDismiss: () -> Unit, onSave: (ExpenseTx) -> Unit, onAddCategory: (Category) -> Unit) {
    var type by remember { mutableStateOf(TxType.EXPENSE) }
    var amtStr by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var catId by remember { mutableStateOf(categories.firstOrNull()?.id ?: "") }
    var showCatSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Column(Modifier.padding(24.dp).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Add Record", fontSize = 22.sp, fontWeight = FontWeight.Black, color = TextPrimary)
            
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceElevated)) {
                listOf(TxType.EXPENSE to "Expense", TxType.INCOME to "Income").forEach { (t, l) ->
                    val sel = type == t
                    val bg by animateColorAsState(if (sel) (if(t==TxType.EXPENSE) ExpenseNeon else IncomeNeon) else Color.Transparent)
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(bg).clickable { type = t }.padding(12.dp), contentAlignment = Alignment.Center) {
                        Text(l, color = if(sel) Color.White else TextMuted, fontWeight = FontWeight.Bold)
                    }
                }
            }

            OutlinedTextField(value = amtStr, onValueChange = { amtStr = it }, label = { Text("Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Note (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Category", color = TextPrimary, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showCatSheet = true }) { Text("+ New Category", color = AccentNeon) }
            }
            
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { c ->
                    val sel = catId == c.id
                    val cColor = Color(c.color.toULong())
                    FilterChip(
                        selected = sel, onClick = { catId = c.id }, label = { Text(c.name) },
                        leadingIcon = { Icon(CategoryIcons[c.iconKey] ?: Icons.Rounded.Category, null, Modifier.size(16.dp)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = cColor, selectedLabelColor = Color.White, selectedLeadingIconColor = Color.White, containerColor = SurfaceElevated)
                    )
                }
            }

            Button(
                onClick = { 
                    val a = amtStr.toDoubleOrNull(); if (a != null && a > 0 && catId.isNotEmpty()) {
                        onSave(ExpenseTx(title = title.ifBlank { categories.find{it.id==catId}?.name ?: "Record" }, amount = a, type = type, categoryId = catId))
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = AccentNeon)
            ) { Text("Save Record", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }

    if (showCatSheet) AddCategorySheet({ showCatSheet = false }) { onAddCategory(it); catId = it.id; showCatSheet = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCategorySheet(onDismiss: () -> Unit, onSave: (Category) -> Unit) {
    var name by remember { mutableStateOf("") }
    var selIcon by remember { mutableStateOf(CategoryIcons.keys.first()) }
    var selColor by remember { mutableStateOf(CategoryColors[0]) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceElevated) {
        Column(Modifier.padding(24.dp).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Create Category", fontSize = 20.sp, fontWeight = FontWeight.Black, color = TextPrimary)
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
            
            Text("Color", color = TextMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(CategoryColors) { c ->
                    Box(Modifier.size(40.dp).clip(CircleShape).background(c).border(if(c==selColor) 3.dp else 0.dp, Color.White, CircleShape).clickable { selColor = c })
                }
            }
            
            Text("Icon", color = TextMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(CategoryIcons.keys.toList()) { k ->
                    val isSel = k == selIcon
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if(isSel) selColor else SurfaceDark).clickable { selIcon = k }, contentAlignment = Alignment.Center) {
                        Icon(CategoryIcons[k]!!, null, tint = if(isSel) Color.White else TextMuted)
                    }
                }
            }

            Button(onClick = { if (name.isNotBlank()) onSave(Category(name = name, iconKey = selIcon, color = selColor.value.toLong())) }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = AccentNeon)) { Text("Create") }
        }
    }
}

// ==========================================
// 9. UTILITIES
// ==========================================
fun formatAmount(a: Double): String {
    val nf = NumberFormat.getNumberInstance(Locale("en", "IN"))
    nf.maximumFractionDigits = 2; nf.minimumFractionDigits = if(a%1==0.0) 0 else 2
    return "₹${nf.format(a)}"
}
fun formatTime(ts: Long): String = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ts))
