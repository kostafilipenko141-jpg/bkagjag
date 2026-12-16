package ua.schoolhelper.app

import androidx.activity.ComponentActivity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONArray
import org.json.JSONObject
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.URL
import java.util.concurrent.Executors

private val DAYS = listOf("Понеділок", "Вівторок", "Середа", "Четвер", "П’ятниця")

data class Lesson(
    var subject: String,
    var homework: String = "",
    var lessonDone: Boolean = false,
    var homeworkDone: Boolean = false
)

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("school_data", MODE_PRIVATE) }
    private val lessons = mutableMapOf<String, MutableList<Lesson>>()
    private var selectedDay = DAYS.first()
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private val worker = Executors.newSingleThreadExecutor()

    private val photoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) recognizePhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadData()
        showMain()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(label: String, action: () -> Unit): Button =
        Button(this).apply { text = label; setOnClickListener { action() } }

    private fun showMain() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        val title = TextView(this).apply {
            text = "📚 Мій шкільний помічник"
            textSize = 23f
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(title)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button("📷 Фото") { photoPicker.launch("image/*") }, LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(button("＋ Урок") { addLesson() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(button("💾 Зберегти") { saveData(); toast("Збережено") }, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(actions)

        val dayScroll = HorizontalScrollView(this)
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        DAYS.forEach { day ->
            dayRow.addView(button(day) {
                selectedDay = day
                renderLessons()
            })
        }
        dayScroll.addView(dayRow)
        root.addView(dayScroll)

        val hint = TextView(this).apply {
            text = "Позначай виконані уроки та домашні завдання. Зміни зберігаються автоматично."
            textSize = 13f
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(hint)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroller = ScrollView(this)
        scroller.addView(content)
        root.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(button("✏️ Виправити") { editDayText() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(button("❔ Довідка") { showHelp() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(bottom)
        setContentView(root)
        renderLessons()
    }

    private fun renderLessons() {
        content.removeAllViews()
        val list = lessons.getOrPut(selectedDay) { mutableListOf() }
        content.addView(TextView(this).apply {
            text = selectedDay
            textSize = 20f
            setPadding(0, dp(8), 0, dp(8))
        })
        if (list.isEmpty()) {
            content.addView(TextView(this).apply {
                text = "Поки немає уроків. Натисни «Фото» або «＋ Урок»."
                textSize = 16f
            })
        }
        list.forEachIndexed { index, lesson ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
            }
            val subjectRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val subject = TextView(this).apply {
                text = lesson.subject
                textSize = 18f
            }
            subjectRow.addView(subject, LinearLayout.LayoutParams(0, -2, 1f))
            subjectRow.addView(CheckBox(this).apply {
                text = "Урок"
                isChecked = lesson.lessonDone
                setOnCheckedChangeListener { _, checked ->
                    lesson.lessonDone = checked
                    saveData()
                }
            })
            subjectRow.addView(button("✏️") { editLesson(index) })
            subjectRow.addView(button("🗑") {
                list.removeAt(index); saveData(); renderLessons()
            })
            card.addView(subjectRow)

            val homeworkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val homeworkText = TextView(this).apply {
                text = if (lesson.homework.isBlank()) "Домашнє завдання не додано" else "Д/з: ${lesson.homework}"
                textSize = 14f
            }
            homeworkRow.addView(homeworkText, LinearLayout.LayoutParams(0, -2, 1f))
            homeworkRow.addView(CheckBox(this).apply {
                text = "Д/з"
                isChecked = lesson.homeworkDone
                setOnCheckedChangeListener { _, checked ->
                    lesson.homeworkDone = checked
                    saveData()
                }
            })
            card.addView(homeworkRow)
            content.addView(card)
            content.addView(View(this).apply { setBackgroundColor(0xFFE0E0E0.toInt()) },
                LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun addLesson() {
        editLessonDialog(null)
    }

    private fun editLesson(index: Int) {
        editLessonDialog(index)
    }

    private fun editLessonDialog(index: Int?) {
        val old = index?.let { lessons.getOrPut(selectedDay) { mutableListOf() }[it] }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), 0) }
        val subject = EditText(this).apply { hint = "Назва предмета"; setText(old?.subject ?: "") }
        val homework = EditText(this).apply { hint = "Домашнє завдання"; setText(old?.homework ?: "") }
        box.addView(subject); box.addView(homework)
        AlertDialog.Builder(this).setTitle("Редагування уроку").setView(box)
            .setPositiveButton("Зберегти") { _, _ ->
                if (subject.text.isNotBlank()) {
                    val item = old ?: Lesson("")
                    item.subject = subject.text.toString().trim()
                    item.homework = homework.text.toString().trim()
                    if (index == null) lessons.getOrPut(selectedDay) { mutableListOf() }.add(item)
                    saveData(); renderLessons()
                }
            }.setNegativeButton("Скасувати", null).show()
    }

    private fun editDayText() {
        val lines = lessons.getOrPut(selectedDay) { mutableListOf() }
            .joinToString("\n") { if (it.homework.isBlank()) it.subject else "${it.subject} — ${it.homework}" }
        val input = EditText(this).apply {
            setText(lines); minLines = 6; gravity = Gravity.TOP
            hint = "Один урок на рядок. Наприклад:\nМатематика — вправи 5–7\nІсторія — прочитати §3"
        }
        AlertDialog.Builder(this).setTitle("Виправити розклад: $selectedDay").setMessage("Зміни текст і натисни «Застосувати».")
            .setView(input).setPositiveButton("Застосувати") { _, _ ->
                val parsed = input.text.lines().map { it.trim() }.filter { it.isNotBlank() }.map { line ->
                    val parts = line.split(Regex("\\s+[—–-]\\s+"), limit = 2)
                    Lesson(parts[0], parts.getOrNull(1) ?: "")
                }
                lessons[selectedDay] = parsed.toMutableList()
                saveData(); renderLessons()
            }.setNegativeButton("Скасувати", null).show()
    }

    private fun recognizePhoto(uri: Uri) {
        AlertDialog.Builder(this).setMessage("Розпізнаю текст на фото. Це може зайняти трохи часу.")
            .setCancelable(false).show().also { dialog ->
                worker.execute {
                    try {
                        val bitmap = loadBitmap(uri)
                        val text = runOcr(bitmap)
                        runOnUiThread {
                            dialog.dismiss()
                            reviewRecognizedText(text)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            dialog.dismiss()
                            AlertDialog.Builder(this).setTitle("Не вдалося розпізнати фото")
                                .setMessage("${e.message}\n\nПеревір підключення до інтернету та спробуй чіткіше фото.")
                                .setPositiveButton("Гаразд", null).show()
                        }
                    }
                }
            }
    }

    private fun loadBitmap(uri: Uri): Bitmap =
        if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri))
        else contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }

    private fun runOcr(bitmap: Bitmap): String {
        val dataDir = File(filesDir, "tesseract")
        val tessDir = File(dataDir, "tessdata")
        if (!tessDir.exists()) tessDir.mkdirs()
        val trained = File(tessDir, "ukr.traineddata")
        if (!trained.exists()) {
            val url = URL("https://github.com/tesseract-ocr/tessdata_fast/raw/main/ukr.traineddata")
            url.openStream().use { input -> trained.outputStream().use { output -> input.copyTo(output) } }
        }
        val api = TessBaseAPI()
        if (!api.init(dataDir.absolutePath, "ukr")) throw IllegalStateException("Не вдалося запустити українське розпізнавання.")
        api.setImage(bitmap)
        val result = api.utF8Text ?: ""
        api.end()
        return result
    }

    private fun reviewRecognizedText(text: String) {
        val input = EditText(this).apply {
            setText(text); minLines = 9; gravity = Gravity.TOP
            hint = "Текст із фото"
        }
        AlertDialog.Builder(this).setTitle("Перевір розпізнаний текст")
            .setMessage("Виправ помилки OCR. Далі можна вручну розподілити уроки по днях.")
            .setView(input)
            .setPositiveButton("Розподілити та замінити") { _, _ ->
                val newSchedule = parseSchedule(input.text.toString())
                lessons.clear()
                DAYS.forEach { lessons[it] = newSchedule[it] ?: mutableListOf() }
                saveData()
                selectedDay = DAYS.first()
                renderLessons()
                toast("Розклад замінено. Перевір усі дні.")
            }.setNegativeButton("Скасувати", null).show()
    }

    private fun parseSchedule(raw: String): Map<String, MutableList<Lesson>> {
        val result = DAYS.associateWith { mutableListOf<Lesson>() }.toMutableMap()
        var currentDay: String? = null
        val dayAliases = mapOf(
            "понеділок" to DAYS[0], "понеділка" to DAYS[0], "пн" to DAYS[0],
            "вівторок" to DAYS[1], "вівторка" to DAYS[1], "вт" to DAYS[1],
            "середа" to DAYS[2], "середу" to DAYS[2], "ср" to DAYS[2],
            "четвер" to DAYS[3], "чт" to DAYS[3],
            "пятниця" to DAYS[4], "п'ятниця" to DAYS[4], "пт" to DAYS[4]
        )
        raw.lines().forEach { original ->
            val line = original.trim().trim('-', '•', '·', ' ')
            if (line.isBlank()) return@forEach
            val normalized = line.lowercase().replace("’", "'")
            val found = dayAliases.entries.firstOrNull { (alias, _) ->
                normalized == alias || normalized.startsWith("$alias ") || normalized.startsWith("$alias:")
            }
            if (found != null) {
                currentDay = found.value
                val rest = line.substringAfter(':', "").trim()
                if (rest.isNotBlank()) result[currentDay]?.add(Lesson(rest))
            } else if (currentDay != null) {
                val cleaned = line.replace(Regex("^\\d+[.)]?\\s*"), "")
                if (cleaned.isNotBlank()) result[currentDay]?.add(Lesson(cleaned))
            }
        }
        return result
    }

    private fun showHelp() {
        AlertDialog.Builder(this).setTitle("Довідка")
            .setMessage(
                "1. Натисни «Фото» та вибери фотографію розкладу українською.\n\n" +
                "2. Перевір розпізнаний текст. OCR може помилятися, тому виправ назви предметів.\n\n" +
                "3. Після імпорту відкрий кожен день і перевір уроки. Кнопка «Виправити» дозволяє переписати список вручну.\n\n" +
                "4. Галочка «Урок» позначає виконання/відвідування, «Д/з» — виконане домашнє завдання.\n\n" +
                "5. Дані зберігаються автоматично. Кнопка «Зберегти» також зберігає їх вручну.\n\n" +
                "Нове фото замінює попередній розклад. Перед підтвердженням можна скасувати імпорт."
            ).setPositiveButton("Зрозуміло", null).show()
    }

    private fun saveData() {
        val obj = JSONObject()
        DAYS.forEach { day ->
            val arr = JSONArray()
            lessons.getOrPut(day) { mutableListOf() }.forEach { l ->
                arr.put(JSONObject().put("subject", l.subject).put("homework", l.homework)
                    .put("lessonDone", l.lessonDone).put("homeworkDone", l.homeworkDone))
            }
            obj.put(day, arr)
        }
        prefs.edit().putString("schedule", obj.toString()).apply()
    }

    private fun loadData() {
        val raw = prefs.getString("schedule", null) ?: return
        try {
            val obj = JSONObject(raw)
            DAYS.forEach { day ->
                val arr = obj.optJSONArray(day) ?: JSONArray()
                val list = mutableListOf<Lesson>()
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    list.add(Lesson(item.optString("subject"), item.optString("homework"),
                        item.optBoolean("lessonDone"), item.optBoolean("homeworkDone")))
                }
                lessons[day] = list
            }
        } catch (_: Exception) { }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
