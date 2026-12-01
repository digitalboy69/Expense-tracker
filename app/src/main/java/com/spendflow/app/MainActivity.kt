package com.spendflow.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

// ---------------- Fintech Dark Palette ----------------
private val BgDark = Color(0xFF090D16)
private val SurfaceDark = Color(0xFF131B2E)
private val SurfaceElevated = Color(0xFF1C2742)
private val AccentIndigo = Color(0xFF6366F1)
private val AccentViolet = Color(0xFF8B5CF6)
private val IncomeGreen = Color(0xFF10B981)
private val ExpenseRose = Color(0xFFF43F5E)
private val WarningAmber = Color(0xFFF59E0B)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)

// ---------------- Data Models ----------------
enum class TxType { EXPENSE, INCOME }

enum class Category(val label: String, val icon: ImageVector, val color: Color) {
    FOOD("Food", Icons.Rounded.Restaurant, Color(0xFFF97316)),
    TRANSPORT("Transport", Icons.Rounded.DirectionsCar, Color(0xFF38BDF8)),
    SHOPPING("Shopping", Icons.Rounded.ShoppingBag, Color(0xFFEC4899)),
    BILLS("Bills", Icons.Rounded.ReceiptLong, Color(0xFFEAB308)),
    HEALTH("Health", Icons.Rounded.Favorite, Color(0xFFEF4444)),
    FUN("Fun", Icons.Rounded.Movie, Color(0xFFA855F7)),
    SALARY("Salary", Icons.Rounded.AccountBalanceWallet, Color(0xFF10B981)),
    OTHER("Other", Icons.Rounded.Category, Color(0xFF64748B))
}

data class ExpenseTx(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amount: Double,
    val type: TxType,
    val category: Category,
    val timestamp: Long = System.currentTimeMillis()
)

// ---------------- Offline Native Storage ----------------
object ExpenseStorage {
    private const val PREF_NAME = "spendflow_native_db"
    private const val KEY_TXS = "transactions"
    private const val KEY_BUDGET = "monthly_budget"
    private const val KEY_CURRENCY = "currency"

    fun loadTransactions(context: Context): List<ExpenseTx> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TXS, null) ?: return defaultSampleData()
        val list = mutableListOf<ExpenseTx>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    ExpenseTx(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        title = obj.optString("title", "Expense"),
                        amount = obj.optDouble("amount", 0.0),
                        type = runCatching { TxType.valueOf(obj.getString("type")) }.getOrDefault(TxType.EXPENSE),
                        category = runCatching { Category.valueOf(obj.getString("category")) }.getOrDefault(Category.OTHER),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
        }
        return list.sortedByDescending { it.timestamp }
    }

    fun saveTransactions(context: Context, list: List<ExpenseTx>) {
        val arr = JSONArray()
        list.forEach { tx ->
            arr.put(
                JSONObject().apply {
                    put("id", tx.id)
                    put("title", tx.title)
                    put("amount", tx.amount)
                    put("type", tx.type.name)
                    put("category", tx.category.name)
                    put("timestamp", tx.timestamp)
                }
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TXS, arr.toString())
            .apply()
    }

    fun loadBudget(context: Context): Double =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getFloat(KEY_BUDGET, 25000f).toDouble()

    fun saveBudget(context: Context, budget: Double) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_BUDGET, budget.toFloat())
            .apply()
    }

    fun loadCurrency(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CURRENCY, "₹") ?: "₹"

    fun saveCurrency(context: Context, currency: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CURRENCY, currency)
            .apply()
    }

    private fun defaultSampleData(): List<ExpenseTx> {
        val now = System.currentTimeMillis()
        return listOf(
            ExpenseTx(title = "Monthly Salary", amount = 55000.0, type = TxType.INCOME, category = Category.SALARY, timestamp = now - 86400000L * 2),
            ExpenseTx(title = "Coffee & Snacks", amount = 320.0, type = TxType.EXPENSE, category = Category.FOOD, timestamp = now - 3600000L * 5),
            ExpenseTx(title = "Metro & Cab", amount = 480.0, type = TxType.EXPENSE, category = Category.TRANSPORT, timestamp = now - 3600000L * 18),
            ExpenseTx(title = "Electricity Bill", amount = 1850.0, type = TxType.EXPENSE, category = Category.BILLS, timestamp = now - 86400000L)
        )
    }
}

private fun formatMoney(amount: Double, currency: String): String {
    val nf = NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        maximumFractionDigits = 2
        minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
    }
    return "$currency${nf.format(amount)}"
}

private fun formatDate(ts: Long): String =
    SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ts))

// ---------------- Activity Entry ----------------
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentIndigo,
                    secondary = AccentViolet,
                    background = BgDark,
                    surface = SurfaceDark,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                SpendFlowApp()
            }
        }
    }
}

// ---------------- Main App UI ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpendFlowApp() {
    val context = LocalContext.current
    var transactions by remember { mutableStateOf(ExpenseStorage.loadTransactions(context)) }
    var budget by remember { mutableDoubleStateOf(ExpenseStorage.loadBudget(context)) }
    var currency by remember { mutableStateOf(ExpenseStorage.loadCurrency(context)) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFilter by remember { mutableStateOf<Category?>(null) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }

    val currencies = listOf("₹", "$", "€", "£")

    fun addTransaction(tx: ExpenseTx) {
        val updated = listOf(tx) + transactions
        transactions = updated
        ExpenseStorage.saveTransactions(context, updated)
    }

    fun deleteTransaction(id: String) {
        val updated = transactions.filterNot { it.id == id }
        transactions = updated
        ExpenseStorage.saveTransactions(context, updated)
    }

    val totalIncome = transactions.filter { it.type == TxType.INCOME }.sumOf { it.amount }
    val totalExpense = transactions.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
    val balance = totalIncome - totalExpense

    Scaffold(
        containerColor = BgDark,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SpendFlow",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Personal Expense Tracker",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceDark)
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                            .clickable {
                                val next = currencies[(currencies.indexOf(currency) + 1) % currencies.size]
                                currency = next
                                ExpenseStorage.saveCurrency(context, next)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(currency, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    IconButton(
                        onClick = { showBudgetDialog = true },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceDark)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Budget", tint = TextPrimary)
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = AccentIndigo,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add", modifier = Modifier.size(28.dp))
            }
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = "Home") },
                    label = { Text("Home") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = AccentIndigo,
                        indicatorColor = AccentIndigo,
                        unselectedIconColor = TextMuted,
                        unselectedTextColor = TextMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.PieChart, contentDescription = "Analytics") },
                    label = { Text("Analytics") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = AccentIndigo,
                        indicatorColor = AccentIndigo,
                        unselectedIconColor = TextMuted,
                        unselectedTextColor = TextMuted
                    )
                )
            }
        }
    ) { innerPadding ->
        if (selectedTab == 0) {
            HomeScreen(
                modifier = Modifier.padding(innerPadding),
                balance = balance,
                income = totalIncome,
                expense = totalExpense,
                budget = budget,
                currency = currency,
                transactions = transactions,
                selectedFilter = selectedFilter,
                onFilterChange = { selectedFilter = it },
                onDelete = ::deleteTransaction
            )
        } else {
            AnalyticsScreen(
                modifier = Modifier.padding(innerPadding),
                transactions = transactions,
                totalExpense = totalExpense,
                budget = budget,
                currency = currency,
                onEditBudget = { showBudgetDialog = true }
            )
        }
    }

    if (showAddSheet) {
        AddTransactionSheet(
            currency = currency,
            onDismiss = { showAddSheet = false },
            onSave = { tx ->
                addTransaction(tx)
                showAddSheet = false
            }
        )
    }

    if (showBudgetDialog) {
        BudgetDialog(
            currentBudget = budget,
            currency = currency,
            onDismiss = { showBudgetDialog = false },
            onSave = { newBudget ->
                budget = newBudget
                ExpenseStorage.saveBudget(context, newBudget)
                showBudgetDialog = false
            }
        )
    }
}

@Composable
fun HomeScreen(
    modifier: Modifier,
    balance: Double,
    income: Double,
    expense: Double,
    budget: Double,
    currency: String,
    transactions: List<ExpenseTx>,
    selectedFilter: Category?,
    onFilterChange: (Category?) -> Unit,
    onDelete: (String) -> Unit
) {
    val filtered = if (selectedFilter == null) transactions else transactions.filter { it.category == selectedFilter }
    val budgetRatio = if (budget > 0) (expense / budget).toFloat().coerceIn(0f, 1f) else 0f
    val remaining = (budget - expense).coerceAtLeast(0.0)
    val budgetBarColor = when {
        budgetRatio >= 1f -> ExpenseRose
        budgetRatio >= 0.8f -> WarningAmber
        else -> IncomeGreen
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Gradient Balance Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(AccentIndigo, AccentViolet, Color(0xFF4F46E5))))
                    .padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column {
                        Text("Total Balance", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = formatMoney(balance, currency),
                            color = Color.White,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SummaryPill(
                            modifier = Modifier.weight(1f),
                            label = "Income",
                            amount = formatMoney(income, currency),
                            icon = Icons.Rounded.ArrowDownward,
                            tint = IncomeGreen
                        )
                        SummaryPill(
                            modifier = Modifier.weight(1f),
                            label = "Spent",
                            amount = formatMoney(expense, currency),
                            icon = Icons.Rounded.ArrowUpward,
                            tint = ExpenseRose
                        )
                    }
                }
            }
        }

        // Monthly Budget Bar
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(SurfaceDark)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Monthly Budget", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${formatMoney(remaining, currency)} left",
                        color = budgetBarColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                LinearProgressIndicator(
                    progress = { budgetRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    color = budgetBarColor,
                    trackColor = SurfaceElevated
                )
                Text(
                    "${formatMoney(expense, currency)} spent of ${formatMoney(budget, currency)}",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        // Category Filters
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedFilter == null,
                        onClick = { onFilterChange(null) },
                        label = { Text("All") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentIndigo,
                            selectedLabelColor = Color.White,
                            containerColor = SurfaceDark,
                            labelColor = TextMuted
                        )
                    )
                }
                items(Category.entries) { cat ->
                    FilterChip(
                        selected = selectedFilter == cat,
                        onClick = { onFilterChange(if (selectedFilter == cat) null else cat) },
                        label = { Text(cat.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cat.color,
                            selectedLabelColor = Color.White,
                            containerColor = SurfaceDark,
                            labelColor = TextMuted
                        )
                    )
                }
            }
        }

        item {
            Text(
                text = "Transactions (${filtered.size})",
                color = TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (filtered.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(SurfaceDark)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No transactions yet. Tap + to add one!", color = TextMuted, fontSize = 14.sp)
                }
            }
        } else {
            items(filtered, key = { it.id }) { tx ->
                TransactionRow(tx = tx, currency = currency, onDelete = { onDelete(tx.id) })
            }
        }

        item { Spacer(Modifier.height(76.dp)) }
    }
}

@Composable
fun SummaryPill(
    modifier: Modifier,
    label: String,
    amount: String,
    icon: ImageVector,
    tint: Color
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.22f))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        }
        Column {
            Text(label, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
            Text(amount, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun TransactionRow(tx: ExpenseTx, currency: String, onDelete: () -> Unit) {
    val isIncome = tx.type == TxType.INCOME
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SurfaceDark)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tx.category.color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(tx.category.icon, contentDescription = tx.category.label, tint = tx.category.color)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(tx.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${tx.category.label} • ${formatDate(tx.timestamp)}", color = TextMuted, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = (if (isIncome) "+" else "-") + formatMoney(tx.amount, currency),
                color = if (isIncome) IncomeGreen else ExpenseRose,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = "Delete",
                tint = TextMuted.copy(alpha = 0.6f),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(18.dp)
                    .clickable { onDelete() }
            )
        }
    }
}

@Composable
fun AnalyticsScreen(
    modifier: Modifier,
    transactions: List<ExpenseTx>,
    totalExpense: Double,
    budget: Double,
    currency: String,
    onEditBudget: () -> Unit
) {
    val grouped = transactions
        .filter { it.type == TxType.EXPENSE }
        .groupBy { it.category }
        .mapValues { (_, list) -> list.sumOf { it.amount } }
        .entries
        .sortedByDescending { it.value }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(SurfaceDark)
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Spending Breakdown", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(190.dp)) {
                    Canvas(modifier = Modifier.size(170.dp)) {
                        val stroke = 28.dp.toPx()
                        if (totalExpense <= 0.0) {
                            drawArc(
                                color = SurfaceElevated,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = stroke)
                            )
                        } else {
                            var startAngle = -90f
                            grouped.forEach { (cat, amt) ->
                                val sweep = (amt / totalExpense * 360.0).toFloat()
                                drawArc(
                                    color = cat.color,
                                    startAngle = startAngle,
                                    sweepAngle = (sweep - 2f).coerceAtLeast(1f),
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Butt)
                                )
                                startAngle += sweep
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Total Spent", color = TextMuted, fontSize = 12.sp)
                        Text(formatMoney(totalExpense, currency), color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    }
                }
                Button(
                    onClick = onEditBudget,
                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Monthly Limit: ${formatMoney(budget, currency)} (Edit)", color = TextPrimary)
                }
            }
        }

        items(grouped) { (cat, amt) ->
            val pct = if (totalExpense > 0) (amt / totalExpense).toFloat() else 0f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SurfaceDark)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(cat.icon, contentDescription = cat.label, tint = cat.color, modifier = Modifier.size(20.dp))
                        Text(cat.label, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "${formatMoney(amt, currency)} (${(pct * 100).toInt()}%)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    color = cat.color,
                    trackColor = SurfaceElevated
                )
            }
        }

        item { Spacer(Modifier.height(76.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionSheet(
    currency: String,
    onDismiss: () -> Unit,
    onSave: (ExpenseTx) -> Unit
) {
    var txType by remember { mutableStateOf(TxType.EXPENSE) }
    var title by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(Category.FOOD) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("New Transaction", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(TxType.EXPENSE to "Expense", TxType.INCOME to "Income").forEach { (type, label) ->
                    val active = txType == type
                    val bg = if (active) (if (type == TxType.EXPENSE) ExpenseRose else IncomeGreen) else SurfaceElevated
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(bg)
                            .clickable {
                                txType = type
                                if (type == TxType.INCOME) selectedCategory = Category.SALARY
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount ($currency)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            // Quick amount add chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(100, 500, 1000, 2000).forEach { quick ->
                    AssistChip(
                        onClick = {
                            val current = amountText.toDoubleOrNull() ?: 0.0
                            amountText = (current + quick).toInt().toString()
                        },
                        label = { Text("+$quick", color = TextPrimary, fontSize = 12.sp) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceElevated)
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title (e.g. Lunch, Uber, Rent)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )

            Text("Category", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Category.entries) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.label) },
                        leadingIcon = {
                            Icon(cat.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cat.color,
                            selectedLabelColor = Color.White,
                            selectedLeadingIconColor = Color.White,
                            containerColor = SurfaceElevated,
                            labelColor = TextMuted,
                            iconColor = cat.color
                        )
                    )
                }
            }

            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: return@Button
                    if (amt <= 0) return@Button
                    val cleanTitle = title.trim().ifEmpty { selectedCategory.label }
                    onSave(
                        ExpenseTx(
                            title = cleanTitle,
                            amount = amt,
                            type = txType,
                            category = selectedCategory
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentIndigo)
            ) {
                Text("Save Transaction", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

@Composable
fun BudgetDialog(
    currentBudget: Double,
    currency: String,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    var text by remember { mutableStateOf(currentBudget.toInt().toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Monthly Budget ($currency)", color = TextPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val v = text.toDoubleOrNull()
                    if (v != null && v > 0) onSave(v)
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentIndigo)
            ) {
                Text("Save", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}
