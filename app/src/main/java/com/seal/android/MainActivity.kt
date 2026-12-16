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
private data class Student(val id: String, val name: String, val phone: String, val fee: Double, val subjects: Map<String, Double>, val groupNumber: Int? = null)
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
private data class Payment(val studentId: String, val subjectId: String, val month: String, val amount: Double)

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
    var registrationSearch by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf(0) }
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
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("SEAL", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                Text("إدارة اشتراكات الطلاب", style = MaterialTheme.typography.bodyMedium)
            }
            if (session != null) TextButton(onClick = { SessionStore.clear(context); session = null; subjects = emptyList(); students = emptyList(); payments = emptyList(); registrations = emptyList(); selectedTab = "students" }) { Text("خروج") }
        }
        HorizontalDivider()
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
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("أهلًا، ${s.name}", fontWeight = FontWeight.Bold)
                        Text(if (s.role == "owner") "المالك • صلاحية كاملة" else "معلم • المواد المخصصة لك", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    TextButton(onClick = { reload(s) }, enabled = !busy) { Text("تحديث") }
                    if (selectedTab == "students") Button(onClick = { newStudentName = ""; newStudentPhone = ""; newStudentGroup = false; newStudentSubject = if (selectedSubject != "all") selectedSubject else subjects.firstOrNull()?.id.orEmpty(); newStudentFee = subjects.find { it.id == newStudentSubject }?.fee?.toString() ?: "0"; showAddStudent = true }, enabled = !busy && subjects.isNotEmpty()) { Text("إضافة طالب") }
                }
                if (s.role == "owner") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = selectedTab == "students", onClick = { selectedTab = "students" }, label = { Text("كشف الحسابات") })
                        FilterChip(selected = selectedTab == "registrations", onClick = { selectedTab = "registrations" }, label = { Text("سجل تسجيلات العلوم (${registrations.size})") })
                    }
                }
                if (selectedTab == "registrations" && s.role == "owner") {
                    ScienceRegistrationPanel(
                        registrations = registrations,
                        search = registrationSearch,
                        onSearchChange = { registrationSearch = it }
                    )
                } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryCard("الطلاب", students.size.toString(), Modifier.weight(1f))
                    val paid = students.count { st -> payments.any { it.studentId == st.id && it.month == month && (selectedSubject == "all" || it.subjectId == selectedSubject) } }
                    SummaryCard("دفعوا", paid.toString(), Modifier.weight(1f))
                    SummaryCard("لم يدفعوا", (students.size - paid).coerceAtLeast(0).toString(), Modifier.weight(1f))
                }
                if (s.role == "owner") {
                    Text("الأولى: ${students.count { it.groupNumber == 1 }} طالب  •  الثانية: ${students.count { it.groupNumber == 2 }} طالب", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp))
                }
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
                if (s.role == "owner") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(selected = selectedGroup == 0, onClick = { selectedGroup = 0 }, label = { Text("كل المجموعات") })
                        FilterChip(selected = selectedGroup == 1, onClick = { selectedGroup = 1 }, label = { Text("الأولى") })
                        FilterChip(selected = selectedGroup == 2, onClick = { selectedGroup = 2 }, label = { Text("الثانية") })
                    }
                }
                val visible = students.filter { st ->
                    (search.isBlank() || st.name.contains(search, true) || st.phone.contains(search)) &&
                    (selectedSubject == "all" || st.subjects.containsKey(selectedSubject)) &&
                    (selectedGroup == 0 || st.groupNumber == selectedGroup)
                }
                Text("${visible.size} طالب", modifier = Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.SemiBold)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp))
                if (info.isNotBlank()) Text(info, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(visible, key = { it.id }) { student ->
                        val subjectIds = if (selectedSubject == "all") student.subjects.keys else listOf(selectedSubject)
                        val dueSubjects = subjectIds.filter { id -> payments.none { it.studentId == student.id && it.subjectId == id && it.month == month } }
                        val paidSubjects = subjectIds.size - dueSubjects.size
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(student.name, fontWeight = FontWeight.Bold)
                                        if (student.phone.isNotBlank()) Text(student.phone, style = MaterialTheme.typography.bodySmall)
                                        if (student.groupNumber != null) Text(if (student.groupNumber == 1) "مجموعة العلوم الأولى" else "مجموعة العلوم الثانية", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    AssistChip(onClick = {}, label = { Text(if (dueSubjects.isEmpty() && subjectIds.isNotEmpty()) "تم الدفع" else if (paidSubjects > 0) "دفع جزئي" else "لم يدفع") })
                                }
                                Text("المواد: " + student.subjects.keys.mapNotNull { id -> subjects.find { it.id == id }?.name }.joinToString("، "), style = MaterialTheme.typography.bodySmall)
                                if (dueSubjects.isNotEmpty()) {
                                    Button(onClick = {
                                        val sid = dueSubjects.first()
                                        paymentStudent = student
                                        paymentAmount = (student.subjects[sid] ?: student.fee).toString()
                                        paymentNote = ""
                                    }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل دفع") }
                                } else {
                                    Text("اشتراك هذا الشهر مسجل", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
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
                    val subjectId = if (selectedSubject != "all") selectedSubject else st.subjects.keys.firstOrNull()
                    if (subjectId == null) { error = "الطالب غير مرتبط بمادة"; return@TextButton }
                    scope.launch {
                        busy = true; error = ""
                        try {
                            withContext(Dispatchers.IO) { SealApi.recordPayment(session!!, st.id, subjectId, month, paymentAmount.toDouble(), paymentNote) }
                            paymentStudent = null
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
    onSearchChange: (String) -> Unit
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
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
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
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(16.dp), elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(title, style = MaterialTheme.typography.bodySmall)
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
        val registrationJson = if (session.role == "owner") JSONArray(request("/rest/v1/science_group_registrations?select=id,full_name,phone,group_number,status,linked_student_id,created_at&order=created_at.asc", token = session.accessToken)) else JSONArray()
        val registrationList = (0 until registrationJson.length()).map { i ->
            val o = registrationJson.getJSONObject(i)
            ScienceRegistration(o.getString("id"), o.optString("full_name"), o.optString("phone"), o.optInt("group_number"), o.optString("status"), o.optString("created_at"))
        }
        val groupByStudent = (0 until registrationJson.length()).mapNotNull { i ->
            val o = registrationJson.getJSONObject(i)
            val studentId = o.optString("linked_student_id")
            if (o.optString("status") == "approved" && studentId.isNotBlank() && studentId != "null") studentId to o.optInt("group_number") else null
        }.toMap()
        val studentJson = JSONArray(request("/rest/v1/students?select=id,full_name,phone,monthly_fee,status,student_subjects(subject_id,monthly_fee,status)&status=neq.archived&order=full_name.asc", token = session.accessToken))
        val studentList = (0 until studentJson.length()).map { i ->
            val o = studentJson.getJSONObject(i)
            val links = o.optJSONArray("student_subjects") ?: JSONArray()
            val mapped = mutableMapOf<String, Double>()
            for (j in 0 until links.length()) {
                val l = links.getJSONObject(j)
                if (l.optString("status") == "active") mapped[l.getString("subject_id")] = l.optDouble("monthly_fee", o.optDouble("monthly_fee", 0.0))
            }
            Student(o.getString("id"), o.optString("full_name"), o.optString("phone"), o.optDouble("monthly_fee", 0.0), mapped, groupByStudent[o.getString("id")])
        }.filter { it.subjects.isNotEmpty() }
        val paymentJson = JSONArray(request("/rest/v1/payments?select=student_id,subject_id,period_month,amount&order=period_month.desc", token = session.accessToken))
        val paymentList = (0 until paymentJson.length()).map { i ->
            val o = paymentJson.getJSONObject(i); Payment(o.getString("student_id"), o.getString("subject_id"), o.getString("period_month").take(7), o.optDouble("amount", 0.0))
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
