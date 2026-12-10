package kz.emberdi.shiftpulse

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kz.emberdi.shiftpulse.ui.theme.ShiftPulseTheme

data class ShiftItem(
    val id: String = "",
    val title: String = "",
    val hours: Double = 0.0,
    val done: Boolean = false,
    val createdAt: Long = 0L
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShiftPulseTheme {
                ShiftPulseApp()
            }
        }
    }
}

@Composable
fun ShiftPulseApp() {
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }

    var userId by remember { mutableStateOf(auth.currentUser?.uid) }
    var userEmail by remember { mutableStateOf(auth.currentUser?.email ?: "") }

    if (userId == null) {
        AuthScreen(
            onAuthSuccess = { uid, email ->
                userId = uid
                userEmail = email
            }
        )
    } else {
        MainTrackerScreen(
            db = db,
            userId = userId!!,
            userEmail = userEmail,
            onSignOut = {
                auth.signOut()
                userId = null
                userEmail = ""
            }
        )
    }
}

@Composable
fun AuthScreen(
    onAuthSuccess: (String, String) -> Unit
) {
    val auth = remember { FirebaseAuth.getInstance() }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isRegister by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "ShiftPulse",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isRegister) "Создание аккаунта" else "Вход в аккаунт",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it; errorMessage = null },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; errorMessage = null },
                label = { Text("Пароль (от 6 символов)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    val cleanEmail = email.trim()
                    if (cleanEmail.isEmpty() || password.length < 6) {
                        errorMessage = "Введите корректный email и пароль от 6 символов"
                        return@Button
                    }
                    isLoading = true
                    errorMessage = null
                    val task = if (isRegister) {
                        auth.createUserWithEmailAndPassword(cleanEmail, password)
                    } else {
                        auth.signInWithEmailAndPassword(cleanEmail, password)
                    }
                    task.addOnCompleteListener { result ->
                        isLoading = false
                        if (result.isSuccessful) {
                            val current = auth.currentUser
                            if (current != null) {
                                onAuthSuccess(current.uid, current.email ?: cleanEmail)
                            }
                        } else {
                            errorMessage = result.exception?.localizedMessage ?: "Ошибка авторизации"
                        }
                    }
                },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Text(if (isRegister) "Зарегистрироваться" else "Войти")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            TextButton(onClick = {
                isRegister = !isRegister
                errorMessage = null
            }) {
                Text(
                    if (isRegister) "Уже есть аккаунт? Войти"
                    else "Нет аккаунта? Зарегистрироваться"
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTrackerScreen(
    db: FirebaseFirestore,
    userId: String,
    userEmail: String,
    onSignOut: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<ShiftItem>>(emptyList()) }
    var showAddDialog by remember { mutableStateOf(false) }

    val userShiftsRef = remember(userId) {
        db.collection("users").document(userId).collection("shifts")
    }

    DisposableEffect(userId) {
        val listener = userShiftsRef
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    items = snapshot.documents.mapNotNull { doc ->
                        val title = doc.getString("title") ?: return@mapNotNull null
                        val hours = doc.getDouble("hours") ?: 0.0
                        val done = doc.getBoolean("done") ?: false
                        val createdAt = doc.getLong("createdAt") ?: 0L
                        ShiftItem(
                            id = doc.id,
                            title = title,
                            hours = hours,
                            done = done,
                            createdAt = createdAt
                        )
                    }
                }
            }
        onDispose { listener.remove() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (selectedTab) {
                            0 -> "ShiftPulse — Смены и задачи"
                            1 -> "Статистика"
                            else -> "О приложении"
                        }
                    )
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Добавить запись")
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.ListAlt, contentDescription = "Записи") },
                    label = { Text("Записи") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.BarChart, contentDescription = "Сводка") },
                    label = { Text("Сводка") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Info, contentDescription = "О приложении") },
                    label = { Text("О приложении") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> ShiftsListTab(
                    items = items,
                    onToggleDone = { item ->
                        userShiftsRef.document(item.id).update("done", !item.done)
                    },
                    onDelete = { item ->
                        userShiftsRef.document(item.id).delete()
                    }
                )
                1 -> StatsTab(items = items)
                2 -> AboutTab(
                    userEmail = userEmail,
                    onSignOut = onSignOut
                )
            }
        }
    }

    if (showAddDialog) {
        AddShiftDialog(
            onDismiss = { showAddDialog = false },
            onSave = { title, hours ->
                val data = hashMapOf(
                    "title" to title,
                    "hours" to hours,
                    "done" to false,
                    "createdAt" to System.currentTimeMillis()
                )
                userShiftsRef.add(data)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun ShiftsListTab(
    items: List<ShiftItem>,
    onToggleDone: (ShiftItem) -> Unit,
    onDelete: (ShiftItem) -> Unit
) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "Пока нет записей. Нажмите + чтобы добавить смену или задачу.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(items, key = { it.id }) { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onToggleDone(item) }) {
                        Icon(
                            imageVector = if (item.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = "Статус выполнения"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Часы: ${item.hours} ч · ${if (item.done) "Выполнено" else "В работе"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onDelete(item) }) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "Удалить"
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatsTab(items: List<ShiftItem>) {
    val totalCount = items.size
    val completedCount = items.count { it.done }
    val totalHours = items.sumOf { it.hours }
    val completedHours = items.filter { it.done }.sumOf { it.hours }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StatCard(label = "Всего смен и задач", value = "$totalCount")
        StatCard(label = "Выполнено записей", value = "$completedCount из $totalCount")
        StatCard(label = "Учтено часов всего", value = "$totalHours ч")
        StatCard(label = "Выполнено по часам", value = "$completedHours ч")
    }
}

@Composable
fun StatCard(label: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun AboutTab(
    userEmail: String,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ShiftPulse",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Мобильное приложение для учёта смен, задач и прогресса с облачной синхронизацией.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Автор: Emberdi Nurdaulet",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Аккаунт: $userEmail",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Logout, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Выйти из аккаунта")
        }
    }
}

@Composable
fun AddShiftDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var hoursText by remember { mutableStateOf("8") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новая запись") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("Название смены или задачи") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { hoursText = it; error = null },
                    label = { Text("Часы") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanTitle = title.trim()
                val parsedHours = hoursText.replace(",", ".").toDoubleOrNull()
                if (cleanTitle.isEmpty()) {
                    error = "Введите название"
                    return@Button
                }
                if (parsedHours == null || parsedHours < 0.0) {
                    error = "Укажите корректное число часов"
                    return@Button
                }
                onSave(cleanTitle, parsedHours)
            }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}