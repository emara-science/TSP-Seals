package com.seal.android

import android.os.Bundle
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private data class SealSession(val accessToken: String, val refreshToken: String, val userId: String, val role: String, val name: String)
private data class Subject(val id: String, val name: String, val fee: Double)
private data class Student(val id: String, val name: String, val phone: String, val fee: Double, val subjects: Map<String, Double>)
private data class ScienceRegistration(val id: String, val name: String, val phone: String, val groupNumber: Int, val status: String, val createdAt: String)

private object SessionStore {
    private const val PREFS = "seal_secure_session"
    private const val REFRESH = "refresh_token"
    private fun prefs(context: Context): SharedPreferences {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(context, PREFS, key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }
    fun read(context: Context): String? = prefs(context).getString(REFRESH, null)
    fun save(context: Context, token: String) { prefs(context).edit().putString(REFRESH, token).apply() }
    fun clear(context: Context) { prefs(context).edit().clear().apply() }
}
private data class DashboardData(val subjects: List<Subject>, val students: List<Student>, val payments: List<Payment>, val registrations: List<ScienceRegistration>)
private data class Payment(val studentId: String, val subjectId: String, val month: String, val amount: Double, val note: String, val paidAt: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF173D66), onPrimary = androidx.compose.ui.graphics.Color.White, secondary = androidx.compose.ui.graphics.Color(0xFF258A78), background = androidx.compose.ui.graphics.Color(0xFFF3F6FA), surface = androidx.compose.ui.graphics.Color.White, surfaceVariant = androidx.compose.ui.graphics.Color(0xFFEAF0F6), onSurface = androidx.compose.ui.graphics.Color(0xFF172536), onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF526276), error = androidx.compose.ui.graphics.Color(0xFFB42318))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    SealApp()
                }
            }
        }
    }
}

@Composable
private fun SealApp() {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var session by remember { mutableStateOf<SealSession?>(null) }
    var restoringSession by remember { mutableStateOf(true) }
    var subjects by remember { mutableStateOf(listOf<Subject>()) }
    var students by remember { mutableStateOf(listOf<Student>()) }
    var payments by remember { mutableStateOf(listOf<Payment>()) }
    var registrations by remember { mutableStateOf(listOf<ScienceRegistration>()) }
    var selectedTab by remember { mutableStateOf("students") }
    var namesOnlyMode by remember { mutableStateOf(false) }
    var registrationSearch by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf("all") }
    var month by remember { mutableStateOf(LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var paymentStudent by remember { mutableStateOf<Student?>(null) }
    var paymentAmount by remember { mutableStateOf("") }
    var paymentNote by remember { mutableStateOf("") }
    var paymentSubjectId by remember { mutableStateOf<String?>(null) }
    var approvalRegistration by remember { mutableStateOf<ScienceRegistration?>(null) }
    var approvalFee by remember { mutableStateOf("200") }
    var showAddStudent by remember { mutableStateOf(false) }
    var newStudentName by remember { mutableStateOf("") }
    var newStudentPhone by remember { mutableStateOf("") }
    var newStudentFee by remember { mutableStateOf("") }
    var newStudentSubject by remember { mutableStateOf("") }
    var newStudentGroup by remember { mutableStateOf(false) }

    fun reload(s: SealSession) {
        scope.launch {
            busy = true; error = ""
            try {
                val data = withContext(Dispatchers.IO) { SealApi.loadDashboard(s) }
                subjects = data.subjects
                students = data.students
                payments = data.payments
                registrations = data.registrations
                if (selectedSubject != "all" && subjects.none { it.id == selectedSubject }) selectedSubject = "all"
                info = "تم تحديث البيانات"
            } catch (e: Exception) { error = e.message ?: "تعذر تحميل البيانات" }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        try {
            val saved = withContext(Dispatchers.IO) { SessionStore.read(context) }
            if (!saved.isNullOrBlank()) {
                val restored = withContext(Dispatchers.IO) { SealApi.restoreSession(saved) }
                withContext(Dispatchers.IO) { SessionStore.save(context, restored.refreshToken) }
                session = restored
                reload(restored)
            }
        } catch (_: Exception) {
            withContext(Dispatchers.IO) { SessionStore.clear(context) }
            session = null
        } finally { restoringSession = false }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("SEAL", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onPrimary)
                    Text("منظومة إدارة الطلاب والحسابات", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.86f))
                    Text("الإصدار 1.3 • لوحة الإدارة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f))
                }
                if (session != null) {
                    TextButton(onClick = {
                        SessionStore.clear(context); session = null; subjects = emptyList()
                        students = emptyList(); payments = emptyList(); registrations = emptyList(); selectedTab = "students"
                    }) { Text("خروج", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
                }
            }
        }
        if (restoringSession) {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("جارٍ استعادة تسجيل الدخول...")
            }
        } else if (session == null) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("تسجيل الدخول", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("الدخول مخصص للمالك والمدرسين المعتمدين فقط.")
                OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Button(onClick = {
                    scope.launch {
                        busy = true; error = ""
                        try {
                            val loggedIn = withContext(Dispatchers.IO) { SealApi.login(username, password) }
                            withContext(Dispatchers.IO) { SessionStore.save(context, loggedIn.refreshToken) }
                            session = loggedIn
                            reload(loggedIn)
                        }
                        catch (e: Exception) { error = e.message ?: "فشل تسجيل الدخول" }
                        busy = false
                    }
                }, enabled = !busy && username.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "جارٍ تسجيل الدخول..." else "دخول")
                }
            }
        } else {
            val s = session!!
            val canViewScienceRegistrations = s.role == "owner" || (s.role == "teacher" && subjects.any { it.name.contains("علوم") })
            Column(Modifier.fillMaxSize().padding(horizontal = if (namesOnlyMode) 8.dp else 16.dp)) {
                if (namesOnlyMode) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(when (selectedTab) { "registrations" -> "عرض التسجيلات"; "payments" -> "عرض المدفوعات"; else -> "قائمة الأسماء" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { namesOnlyMode = false }) { Text("رجوع") }
                    }
                } else {
                Card(
                    Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("مرحبًا، ${s.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(if (s.role == "owner") "حساب المالك • تحكم كامل" else "حساب المدرس • المواد المخصصة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        OutlinedButton(onClick = { reload(s) }, enabled = !busy) { Text("تحديث") }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NavigationCard("الطلاب", "كشف الحسابات", selectedTab == "students", Modifier.weight(1f)) { selectedTab = "students" }
                    NavigationCard("المدفوعات", "سجل التحصيل", selectedTab == "payments", Modifier.weight(1f)) { selectedTab = "payments" }
                    if (canViewScienceRegistrations) NavigationCard("التسجيلات", "${registrations.count { it.status == "pending" }} قيد المراجعة", selectedTab == "registrations", Modifier.weight(1f)) { selectedTab = "registrations" }
                }
                }
                if (namesOnlyMode) {
                    when (selectedTab) {
                        "registrations" -> ScienceRegistrationPanel(
                            registrations = registrations,
                            search = registrationSearch,
                            onSearchChange = { registrationSearch = it },
                            onApprove = { approvalRegistration = it; approvalFee = subjects.firstOrNull { sub -> sub.name.contains("علوم") }?.fee?.takeIf { fee -> fee > 0 }?.toString() ?: "200" },
                            onReject = { item ->
                                scope.launch {
                                    busy = true; error = ""
                                    try { withContext(Dispatchers.IO) { SealApi.rejectScienceRegistration(s, item.id) }; reload(s); info = "تم رفض طلب ${item.name}" }
                                    catch (e: Exception) { error = e.message ?: "تعذر رفض الطلب" }
                                    busy = false
                                }
                            }
                        )
                        "payments" -> PaymentsPanel(payments, students, subjects, month, { month = it }, search, { search = it })
                        else -> {
                            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp), label = { Text("ابحث عن اسم") }, singleLine = true)
                            val nameResults = students.filter { it.name.contains(search, true) }
                            Text("${nameResults.size} اسم", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                                items(nameResults, key = { it.id }) { student ->
                                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                        Text(student.name, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                } else if (selectedTab == "registrations" && canViewScienceRegistrations) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("طلبات التسجيل", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { namesOnlyMode = true }) { Text("تكبير العرض") }
                    }
                    Box(Modifier.weight(1f)) {
                        ScienceRegistrationPanel(
                            registrations = registrations,
                            search = registrationSearch,
                            onSearchChange = { registrationSearch = it },
                            onApprove = { approvalRegistration = it; approvalFee = subjects.firstOrNull { sub -> sub.name.contains("علوم") }?.fee?.takeIf { fee -> fee > 0 }?.toString() ?: "200" },
                            onReject = { item ->
                                scope.launch {
                                    busy = true; error = ""
                                    try {
                                        withContext(Dispatchers.IO) { SealApi.rejectScienceRegistration(s, item.id) }
                                        reload(s); info = "تم رفض طلب ${item.name}"
                                    } catch (e: Exception) { error = e.message ?: "تعذر رفض الطلب" }
                                    busy = false
                                }
                            }
                        )
                    }
                } else if (selectedTab == "payments") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("سجل المدفوعات", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { namesOnlyMode = true }) { Text("تكبير العرض") }
                    }
                    PaymentsPanel(payments, students, subjects, month, { month = it }, search, { search = it })
                } else {
                Text("نظرة عامة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                val paid = students.count { st -> payments.any { it.studentId == st.id && it.month == month && (selectedSubject == "all" || it.subjectId == selectedSubject) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryCard("إجمالي الطلاب", students.size.toString(), Modifier.weight(1f))
                    SummaryCard("سددوا", paid.toString(), Modifier.weight(1f))
                    SummaryCard("متبقي", (students.size - paid).coerceAtLeast(0).toString(), Modifier.weight(1f))
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("بحث باسم الطالب أو رقم الهاتف") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(month, { month = it }, Modifier.fillMaxWidth(), label = { Text("الشهر (YYYY-MM)") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                Text("المادة", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(selected = selectedSubject == "all", onClick = { selectedSubject = "all" }, label = { Text("الكل") })
                    subjects.forEach { subject ->
                        FilterChip(selected = selectedSubject == subject.id, onClick = { selectedSubject = subject.id }, label = { Text(subject.name) })
                    }
                }
                val visible = students.filter { st ->
                    (search.isBlank() || st.name.contains(search, true) || st.phone.contains(search)) &&
                    (selectedSubject == "all" || st.subjects.containsKey(selectedSubject))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${visible.size} طالب", modifier = Modifier.weight(1f).padding(vertical = 8.dp), fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { namesOnlyMode = true }) { Text("تكبير الأسماء") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp))
                if (info.isNotBlank()) Text(info, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(visible, key = { it.id }) { student ->
                        val subjectIds = if (selectedSubject == "all") student.subjects.keys else listOf(selectedSubject)
                        val dueSubjects = subjectIds.filter { id -> payments.filter { it.studentId == student.id && it.subjectId == id && it.month == month }.sumOf { it.amount } < (student.subjects[id] ?: student.fee) }
                        val paidSubjects = subjectIds.size - dueSubjects.size
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(student.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        if (student.phone.isNotBlank()) Text(student.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    AssistChip(onClick = {}, label = { Text(if (dueSubjects.isEmpty() && subjectIds.isNotEmpty()) "مكتمل" else if (paidSubjects > 0) "جزئي" else "مطلوب") })
                                }
                                Divider(color = MaterialTheme.colorScheme.surfaceVariant)
                                subjectIds.forEach { sid ->
                                    val subject = subjects.firstOrNull { it.id == sid }
                                    val fee = student.subjects[sid] ?: student.fee
                                    val paidAmount = payments.filter { it.studentId == student.id && it.subjectId == sid && it.month == month }.sumOf { it.amount }
                                    val remaining = (fee - paidAmount).coerceAtLeast(0.0)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(subject?.name ?: "المادة", fontWeight = FontWeight.SemiBold)
                                            Text("الاشتراك: ${fee.toInt()} ج • المدفوع: ${paidAmount.toInt()} ج", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text(if (remaining <= 0) "مسدد" else "متبقي ${remaining.toInt()} ج",
                                            color = if (remaining <= 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (remaining > 0) {
                                        OutlinedButton(onClick = {
                                            paymentStudent = student
                                            paymentSubjectId = sid
                                            paymentAmount = remaining.toString()
                                            paymentNote = ""
                                        }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل دفعة • ${subject?.name ?: "المادة"}") }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    if (showAddStudent && session != null) {
        AlertDialog(
            onDismissRequest = { showAddStudent = false },
            title = { Text("إضافة طالب جديد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newStudentName, { newStudentName = it }, label = { Text("اسم الطالب بالكامل") }, singleLine = true)
                    OutlinedTextField(newStudentPhone, { newStudentPhone = it }, label = { Text("رقم الهاتف (اختياري)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    Text("المادة")
                    subjects.forEach { sub ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = newStudentSubject == sub.id, onClick = { newStudentSubject = sub.id; newStudentFee = sub.fee.toString() })
                            Text(sub.name)
                        }
                    }
                    OutlinedTextField(newStudentFee, { newStudentFee = it }, label = { Text("الاشتراك الشهري") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = newStudentGroup, onCheckedChange = { newStudentGroup = it })
                        Text("تم ضمه إلى جروب واتساب")
                    }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && newStudentName.isNotBlank() && newStudentSubject.isNotBlank() && (newStudentFee.toDoubleOrNull() ?: -1.0) >= 0, onClick = {
                    scope.launch {
                        busy = true; error = ""
                        try {
                            withContext(Dispatchers.IO) { SealApi.addStudent(session!!, newStudentName.trim(), newStudentPhone.trim(), newStudentSubject, newStudentFee.toDouble(), newStudentGroup) }
                            showAddStudent = false
                            session?.let { reload(it) }
                            info = "تمت إضافة الطالب وربطه بمادتك"
                        } catch (e: Exception) { error = e.message ?: "تعذرت إضافة الطالب" }
                        busy = false
                    }
                }) { Text("حفظ الطالب") }
            },
            dismissButton = { TextButton(onClick = { showAddStudent = false }) { Text("إلغاء") } }
        )
    }

    if (approvalRegistration != null && session != null) {
        val requestItem = approvalRegistration!!
        AlertDialog(
            onDismissRequest = { approvalRegistration = null },
            title = { Text("اعتماد تسجيل الطالب") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(requestItem.name, fontWeight = FontWeight.Bold)
                    Text("المجموعة ${requestItem.groupNumber} • ${requestItem.phone}")
                    OutlinedTextField(approvalFee, { approvalFee = it }, label = { Text("الاشتراك الشهري للعلوم") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Text("سيُضاف الطالب إلى كشف العلوم ويُفعّل اشتراكه بعد الاعتماد.")
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && (approvalFee.toDoubleOrNull() ?: 0.0) > 0, onClick = {
                    scope.launch {
                        busy = true; error = ""
                        try {
                            withContext(Dispatchers.IO) { SealApi.approveScienceRegistration(session!!, requestItem.id, approvalFee.toDouble()) }
                            approvalRegistration = null
                            session?.let { reload(it) }
                            info = "تم قبول الطالب ${requestItem.name} وإضافته لكشف العلوم"
                        } catch (e: Exception) { error = e.message ?: "تعذر اعتماد الطالب" }
                        busy = false
                    }
                }) { Text("تأكيد القبول") }
            },
            dismissButton = { TextButton(onClick = { approvalRegistration = null }) { Text("إلغاء") } }
        )
    }

    if (paymentStudent != null && session != null) {
        val st = paymentStudent!!
        AlertDialog(
            onDismissRequest = { paymentStudent = null },
            title = { Text("تسجيل دفعة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(st.name, fontWeight = FontWeight.Bold)
                    OutlinedTextField(paymentAmount, { paymentAmount = it }, label = { Text("المبلغ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(paymentNote, { paymentNote = it }, label = { Text("ملاحظة (اختياري)") })
                    Text("الشهر: $month")
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && paymentAmount.toDoubleOrNull()?.let { it > 0 } == true, onClick = {
                    val subjectId = paymentSubjectId ?: if (selectedSubject != "all") selectedSubject else st.subjects.keys.firstOrNull()
                    if (subjectId == null) { error = "الطالب غير مرتبط بمادة"; return@TextButton }
                    scope.launch {
                        busy = true; error = ""
                        try {
                            withContext(Dispatchers.IO) { SealApi.recordPayment(session!!, st.id, subjectId, month, paymentAmount.toDouble(), paymentNote) }
                            paymentStudent = null
                            paymentSubjectId = null
                            session?.let { reload(it) }
                            info = "تم تسجيل الدفعة"
                        } catch (e: Exception) { error = e.message ?: "تعذر تسجيل الدفعة" }
                        busy = false
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { paymentStudent = null }) { Text("إلغاء") } }
        )
    }
}


@Composable
private fun ScienceRegistrationPanel(
    registrations: List<ScienceRegistration>,
    search: String,
    onSearchChange: (String) -> Unit,
    onApprove: (ScienceRegistration) -> Unit,
    onReject: (ScienceRegistration) -> Unit
) {
    val active = registrations.filter { it.status != "rejected" }
    val pending = registrations.count { it.status == "pending" }
    val groupOne = active.count { it.groupNumber == 1 }
    val groupTwo = active.count { it.groupNumber == 2 }
    val visible = registrations.filter { search.isBlank() || it.name.contains(search, true) || it.phone.contains(search) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("سجل مستقل عن كشف حسابات العلوم", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("الأسماء والأرقام والمجموعات فقط. لا تُنشأ اشتراكات أو تُسجل أي مدفوعات من هذا القسم.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryCard("كل التسجيلات", registrations.size.toString(), Modifier.weight(1f))
            SummaryCard("قيد المراجعة", pending.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryCard("المجموعة الأولى", "$groupOne", Modifier.weight(1f))
            SummaryCard("المجموعة الثانية", "$groupTwo", Modifier.weight(1f))
        }
        OutlinedTextField(search, onSearchChange, Modifier.fillMaxWidth(), label = { Text("ابحث بالاسم أو رقم الهاتف") }, singleLine = true)
        Text("${visible.size} تسجيل", fontWeight = FontWeight.SemiBold)
        if (visible.isEmpty()) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Text(if (registrations.isEmpty()) "لا توجد تسجيلات محفوظة حتى الآن." else "لا توجد نتائج مطابقة للبحث.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.secondary)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible, key = { it.id }) { item ->
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                AssistChip(onClick = {}, label = { Text(when (item.status) { "pending" -> "بانتظار المراجعة"; "approved" -> "تمت المراجعة"; "rejected" -> "مرفوض"; else -> item.status }) })
                            }
                            Text("الهاتف: ${item.phone}", style = MaterialTheme.typography.bodyMedium)
                            Text(if (item.groupNumber == 1) "المجموعة الأولى" else "المجموعة الثانية", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
                            Text("تاريخ التسجيل: ${item.createdAt.take(10)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (item.status == "pending") {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onApprove(item) }, modifier = Modifier.weight(1f)) { Text("قبول الطالب") }
                                    OutlinedButton(onClick = { onReject(item) }, modifier = Modifier.weight(1f)) { Text("رفض") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigationCard(title: String, subtitle: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PaymentsPanel(
    payments: List<Payment>,
    students: List<Student>,
    subjects: List<Subject>,
    month: String,
    onMonthChange: (String) -> Unit,
    search: String,
    onSearchChange: (String) -> Unit
) {
    val visible = payments.filter { payment ->
        payment.month == month && (search.isBlank() ||
            students.firstOrNull { it.id == payment.studentId }?.name?.contains(search, true) == true ||
            payment.note.contains(search, true))
    }
    val total = visible.sumOf { it.amount }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("سجل المدفوعات", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryCard("عدد الدفعات", visible.size.toString(), Modifier.weight(1f))
            SummaryCard("إجمالي المحصل", "${total.toInt()} ج", Modifier.weight(1f))
        }
        OutlinedTextField(month, onMonthChange, Modifier.fillMaxWidth(), label = { Text("الشهر (YYYY-MM)") }, singleLine = true)
        OutlinedTextField(search, onSearchChange, Modifier.fillMaxWidth(), label = { Text("ابحث باسم الطالب أو الملاحظة") }, singleLine = true)
        Text("${visible.size} دفعة", fontWeight = FontWeight.SemiBold)
        if (visible.isEmpty()) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Text("لا توجد مدفوعات مطابقة لهذا الشهر.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.secondary)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible) { payment ->
                    val studentName = students.firstOrNull { it.id == payment.studentId }?.name ?: "طالب غير ظاهر"
                    val subjectName = subjects.firstOrNull { it.id == payment.subjectId }?.name ?: "مادة غير معروفة"
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(studentName, fontWeight = FontWeight.Bold)
                                Text(subjectName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                Text("شهر الاشتراك: ${payment.month}", style = MaterialTheme.typography.labelSmall)
                                if (payment.note.isNotBlank()) Text(payment.note, style = MaterialTheme.typography.bodySmall)
                                Text(payment.paidAt.replace("T", " ").take(16), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("${payment.amount.toInt()} ج", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private object SealApi {
    private fun request(path: String, method: String = "GET", token: String? = null, body: JSONObject? = null, prefer: String = "return=minimal"): String {
        val conn = (URL(BuildConfig.SUPABASE_URL + path).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Prefer", prefer)
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val parsed = try { JSONObject(response) } catch (_: Exception) { JSONObject() }
                val pgCode = parsed.optString("code")
                val message = parsed.optString("message").ifBlank { parsed.optString("error").ifBlank { response } }
                throw IllegalStateException(when {
                    code == 401 -> "انتهت الجلسة أو بيانات الدخول غير صحيحة. سجل الخروج ثم الدخول مجددًا."
                    pgCode == "42501" -> message.ifBlank { "لا تسمح صلاحيات حسابك بهذه العملية." }
                    pgCode == "23505" -> "يوجد سجل بنفس البيانات بالفعل. راجع رقم الهاتف أو اشتراك الطالب."
                    code == 403 -> message.ifBlank { "لا تسمح صلاحيات حسابك بهذه العملية." }
                    else -> "خطأ من الخادم ($code): $message"
                })
            }
            return response
        } finally { conn.disconnect() }
    }

    fun login(username: String, password: String): SealSession {
        val body = JSONObject().put("username", username.trim()).put("password", password)
        val auth = JSONObject(request("/functions/v1/username-login", "POST", body = body))
        val access = auth.getString("access_token")
        val refresh = auth.optString("refresh_token")
        val user = JSONObject(request("/auth/v1/user", token = access))
        val uid = user.getString("id")
        val profile = JSONArray(request("/rest/v1/profiles?select=id,role,full_name,display_name&id=eq.${uid}&limit=1", token = access))
        if (profile.length() == 0) throw IllegalStateException("تعذر تحميل بيانات الحساب")
        val p = profile.getJSONObject(0)
        val role = p.optString("role")
        if (role != "owner" && role != "teacher") throw IllegalStateException("هذا الحساب غير مصرح له")
        val name = p.optString("full_name").ifBlank { p.optString("display_name").ifBlank { username } }
        return SealSession(access, refresh, uid, role, name)
    }

    fun restoreSession(refreshToken: String): SealSession {
        val auth = JSONObject(request("/auth/v1/token?grant_type=refresh_token", "POST", body = JSONObject().put("refresh_token", refreshToken)))
        val access = auth.getString("access_token")
        val rotatedRefresh = auth.optString("refresh_token").ifBlank { refreshToken }
        val user = JSONObject(request("/auth/v1/user", token = access))
        val uid = user.getString("id")
        val profile = JSONArray(request("/rest/v1/profiles?select=id,role,full_name,display_name&id=eq.${uid}&limit=1", token = access))
        if (profile.length() == 0) throw IllegalStateException("تعذر تحميل بيانات الحساب")
        val p = profile.getJSONObject(0)
        val role = p.optString("role")
        if (role != "owner" && role != "teacher") throw IllegalStateException("هذا الحساب غير مصرح له")
        val name = p.optString("full_name").ifBlank { p.optString("display_name").ifBlank { "المستخدم" } }
        return SealSession(access, rotatedRefresh, uid, role, name)
    }

    fun loadDashboard(session: SealSession): DashboardData {
        val subjectJson = JSONArray(request("/rest/v1/subjects?select=id,name,monthly_fee,is_active&is_active=eq.true&order=name.asc", token = session.accessToken))
        val subjectList = (0 until subjectJson.length()).map { i ->
            val o = subjectJson.getJSONObject(i); Subject(o.getString("id"), o.getString("name"), o.optDouble("monthly_fee", 0.0))
        }
        val canViewScienceRegistrations = session.role == "owner" || (session.role == "teacher" && subjectList.any { it.name.contains("علوم") })
        val registrationJson = if (canViewScienceRegistrations) JSONArray(request("/rest/v1/science_group_registrations?select=id,full_name,phone,group_number,status,created_at&order=created_at.asc", token = session.accessToken)) else JSONArray()
        val registrationList = (0 until registrationJson.length()).map { i ->
            val o = registrationJson.getJSONObject(i)
            ScienceRegistration(o.getString("id"), o.optString("full_name"), o.optString("phone"), o.optInt("group_number"), o.optString("status"), o.optString("created_at"))
        }
        val studentJson = JSONArray(request("/rest/v1/students?select=id,full_name,phone,monthly_fee,status,student_subjects(subject_id,monthly_fee,status)&status=neq.archived&order=full_name.asc", token = session.accessToken))
        val studentList = (0 until studentJson.length()).map { i ->
            val o = studentJson.getJSONObject(i)
            val links = o.optJSONArray("student_subjects") ?: JSONArray()
            val mapped = mutableMapOf<String, Double>()
            for (j in 0 until links.length()) {
                val l = links.getJSONObject(j)
                if (l.optString("status") == "active") mapped[l.getString("subject_id")] = l.optDouble("monthly_fee", o.optDouble("monthly_fee", 0.0))
            }
            Student(o.getString("id"), o.optString("full_name"), o.optString("phone"), o.optDouble("monthly_fee", 0.0), mapped)
        }.filter { it.subjects.isNotEmpty() }
        val paymentJson = JSONArray(request("/rest/v1/payments?select=student_id,subject_id,period_month,amount,note,paid_at&order=paid_at.desc", token = session.accessToken))
        val paymentList = (0 until paymentJson.length()).map { i ->
            val o = paymentJson.getJSONObject(i); Payment(o.getString("student_id"), o.getString("subject_id"), o.getString("period_month").take(7), o.optDouble("amount", 0.0), o.optString("note"), o.optString("paid_at"))
        }
        return DashboardData(subjectList, studentList, paymentList, registrationList)
    }

    fun addStudent(session: SealSession, name: String, phone: String, subjectId: String, fee: Double, whatsappGroup: Boolean) {
        val body = JSONObject()
            .put("p_full_name", name)
            .put("p_phone", phone)
            .put("p_subject_id", subjectId)
            .put("p_monthly_fee", fee)
            .put("p_whatsapp_group", whatsappGroup)
            .put("p_notes", "")
        request("/rest/v1/rpc/staff_create_student", "POST", session.accessToken, body)
    }

    fun approveScienceRegistration(session: SealSession, registrationId: String, fee: Double) {
        val body = JSONObject().put("p_registration_id", registrationId).put("p_monthly_fee", fee)
        request("/rest/v1/rpc/owner_approve_science_group_registration", "POST", session.accessToken, body)
    }

    fun rejectScienceRegistration(session: SealSession, registrationId: String) {
        val body = JSONObject().put("p_registration_id", registrationId)
        request("/rest/v1/rpc/owner_reject_science_group_registration", "POST", session.accessToken, body)
    }

    fun recordPayment(session: SealSession, studentId: String, subjectId: String, month: String, amount: Double, note: String) {
        require(Regex("\\d{4}-\\d{2}").matches(month)) { "اكتب الشهر بصيغة YYYY-MM" }
        val body = JSONObject().put("student_id", studentId).put("subject_id", subjectId)
            .put("period_month", "$month-01").put("amount", amount).put("note", note)
        request("/rest/v1/payments", "POST", session.accessToken, body)
    }
}
