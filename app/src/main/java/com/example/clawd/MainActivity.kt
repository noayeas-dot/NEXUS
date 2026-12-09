package com.example.clawd

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

class MainActivity : Activity() {
    private val sp by lazy { getSharedPreferences("nexus_data", MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(s: String, size: Float = 16f) = TextView(this).apply {
        text=s; textSize=size; setTextColor(Color.WHITE); setPadding(dp(4),dp(7),dp(4),dp(7))
    }
    private fun button(s:String, action:()->Unit) = Button(this).apply { text=s; setOnClickListener { action() } }
    private fun card(title:String) {
        root.addView(text(title,21f).apply { setTypeface(null,1); setPadding(0,dp(18),0,dp(8)) })
    }
    private fun line() { root.addView(View(this).apply { setBackgroundColor(0xFF344052.toInt()); layoutParams=LinearLayout.LayoutParams(-1,dp(1)) }) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor=Color.rgb(13,18,28); window.navigationBarColor=Color.rgb(13,18,28)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        showHome()
    }
    private fun shell(title:String) {
        root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(16),dp(18),dp(28)); setBackgroundColor(0xFF111722.toInt()) }
        val scroll=ScrollView(this).apply { setBackgroundColor(0xFF111722.toInt()); addView(root) }
        setContentView(scroll)
        root.addView(text("NEXUS  /  $title",25f).apply { setTypeface(null,1) })
        root.addView(button("← Главная") { showHome() })
    }
    private fun showHome() {
        shell("DASHBOARD")
        card("Твой карманный центр управления")
        root.addView(text("Clawd • расписание • инструменты • состояние устройства",14f).apply { setTextColor(0xFF9EADC2.toInt()) })
        root.addView(button("📅 Расписание") { showSchedule() })
        root.addView(button("📊 Состояние телефона") { showDevice() })
        root.addView(button("∑ Калькулятор") { showCalculator() })
        root.addView(button("✍ Рукописный блокнот · S Pen") { showNotebook() })
        root.addView(button("📝 Текстовые заметки") { showNotes() })
        root.addView(button("📋 История буфера") { showClipboard() })
        card("Плавающий Clawd")
        val permission=button("Разрешить показ поверх приложений") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        root.addView(permission)
        val enabled=Switch(this).apply {
            text="Clawd поверх экрана"; setTextColor(Color.WHITE)
            isChecked=sp.getBoolean("enabled",false)
            setOnCheckedChangeListener { _,on ->
                if(on && !Settings.canDrawOverlays(this@MainActivity)) {
                    isChecked=false
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
                } else {
                    sp.edit().putBoolean("enabled",on).apply()
                    val i=Intent(this@MainActivity,OverlayService::class.java)
                    if(on) startForegroundService(i) else stopService(i)
                }
            }
        }
        root.addView(enabled)
        card("Настройки персонажа")
        addSlider("Размер", "size",30,100)
        addSlider("Скорость", "speed",25,100)
    }
    private fun addSlider(label:String,key:String,def:Int,max:Int) {
        root.addView(text(label))
        root.addView(SeekBar(this).apply { this.max=max; progress=Prefs.sp(this@MainActivity).getInt(key,def); setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(s:SeekBar,p:Int,u:Boolean){ if(u) Prefs.sp(this@MainActivity).edit().putInt(key,p).apply() }
            override fun onStartTrackingTouch(s:SeekBar){}; override fun onStopTrackingTouch(s:SeekBar){}
        }) })
    }
    private val days = linkedMapOf(
        Calendar.MONDAY to listOf("Классный час","Английский","История","Химия","Обществознание","Русский","Физкультура","Физкультура"),
        Calendar.TUESDAY to listOf("Английский","Химия","Математика","Математика","Информатика","Математика / статистика","Геометрия"),
        Calendar.WEDNESDAY to listOf("Алгебра","Алгебра","Физика","Физика"),
        Calendar.THURSDAY to listOf("Математика","Математика","Биология","Информатика","Английский","Русский","РМГ"),
        Calendar.FRIDAY to listOf("Информатика","Статистика","Астрономия","Физика","Программирование","Геометрия"),
        Calendar.SATURDAY to listOf("ОБЗР","География","Литература","Литература","История","Обществознание")
    )
    private val starts=listOf("09:00","09:55","11:00","12:05","13:10","14:05","15:00","15:55")
    private val ends=listOf("09:45","10:40","11:45","12:50","13:55","14:50","15:45","16:40")
    private fun dayName(d:Int)= when(d){Calendar.MONDAY->"Понедельник";Calendar.TUESDAY->"Вторник";Calendar.WEDNESDAY->"Среда";Calendar.THURSDAY->"Четверг";Calendar.FRIDAY->"Пятница";Calendar.SATURDAY->"Суббота";else->"Воскресенье"}
    private fun showSchedule() {
        shell("РАСПИСАНИЕ")
        val today=Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        var selected=today
        val daysList=listOf(Calendar.MONDAY,Calendar.TUESDAY,Calendar.WEDNESDAY,Calendar.THURSDAY,Calendar.FRIDAY,Calendar.SATURDAY)
        val area=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        fun render() {
            area.removeAllViews()
            val lessons=days[selected].orEmpty()
            lessons.forEachIndexed { i,s ->
                area.addView(TextView(this).apply { text="${i+1}.  $s\n    ${starts[i]} – ${ends[i]}"; textSize=17f; setTextColor(Color.WHITE); setPadding(dp(12),dp(10),dp(12),dp(10)); background=GradientDrawable().apply{cornerRadius=dp(12).toFloat();setColor(0xFF202B3A.toInt())}; layoutParams=LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(7)} })
            }
            if(lessons.isEmpty()) area.addView(text("Занятий нет"))
        }
        root.addView(Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,daysList.map{dayName(it)})
            setSelection(daysList.indexOf(today).coerceAtLeast(0))
            onItemSelectedListener=object: android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(p:android.widget.AdapterView<*>?){}
                override fun onItemSelected(p:android.widget.AdapterView<*>?,v:View?,pos:Int,id:Long){ selected=daysList[pos]; render() }
            }
        })
        root.addView(area)
        render()
        card("Звонки")
        starts.indices.forEach { root.addView(text("${it+1}: ${starts[it]}–${ends[it]}",14f)) }
        root.addView(text("В расписании использованы подтверждённые тобой изменения: вторник заканчивается геометрией; среда — две алгебры и две физики; пятница — информатика, статистика, астрономия, физика, программирование, геометрия.",13f).apply{setTextColor(0xFF9EADC2.toInt())})
    }
    private fun showDevice() {
        shell("СОСТОЯНИЕ ТЕЛЕФОНА")
        val am=getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val mi=ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
        val totalRam=mi.totalMem; val freeRam=mi.availMem; val used=totalRam-freeRam
        fun mb(v:Long)=String.format(Locale.getDefault(),"%.1f ГБ",v/1073741824.0)
        card("Оперативная память (RAM)")
        root.addView(text("Занято: ${mb(used)} из ${mb(totalRam)}"))
        root.addView(text("Свободно: ${mb(freeRam)}"))
        val stat=android.os.StatFs(filesDir.absolutePath)
        val total=stat.totalBytes; val free=stat.availableBytes
        card("Внутренняя память")
        root.addView(text("Занято: ${mb(total-free)} из ${mb(total)}"))
        root.addView(text("Свободно: ${mb(free)}"))
        val battery=registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp=battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1) ?: -1
        val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
        val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,100) ?: 100
        val status=battery?.getIntExtra(BatteryManager.EXTRA_STATUS,-1) ?: -1
        card("Батарея")
        root.addView(text("Заряд: ${if(level>=0) level*100/scale else "—"}%"))
        root.addView(text("Температура батареи: ${if(temp>=0) "%.1f °C".format(temp/10f) else "недоступна"}"))
        root.addView(text(if(status==BatteryManager.BATTERY_STATUS_CHARGING) "Состояние: заряжается" else "Состояние: не заряжается"))
        card("Важно про температуру")
        root.addView(text("Android обычно не предоставляет сторонним приложениям универсальный доступ к температуре CPU. Здесь показывается температура аккумулятора из системного broadcast, а не выдуманная температура процессора.",14f).apply{setTextColor(0xFFB8C5D8.toInt())})
        root.addView(button("Обновить показатели"){showDevice()})
    }
    private fun showCalculator() {
        shell("КАЛЬКУЛЯТОР")
        val expr=EditText(this).apply{hint="Например: (12+8)*3";textSize=22f;setSingleLine();setTextColor(Color.WHITE);setHintTextColor(0xFF8998AD.toInt())}
        root.addView(expr)
        val result=text("Результат появится здесь",20f); root.addView(result)
        root.addView(button("Вычислить") {
            try {
                val value=ExpressionParser(expr.text.toString()).parse()
                result.text="= $value"
                val old=sp.getString("calc_history","") ?: ""
                sp.edit().putString("calc_history","${expr.text} = $value\n$old".take(12000)).apply()
            } catch(e:Exception){ result.text="Проверь выражение: ${e.message ?: "ошибка"}" }
        })
        val keys=listOf("7","8","9","÷","4","5","6","×","1","2","3","−","0",".","(",")","+","^","√","sin(","cos(","tan(","log(","ln(","π")
        keys.chunked(4).forEach { group ->
            root.addView(LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;group.forEach{k->addView(Button(this@MainActivity).apply{text=k;layoutParams=LinearLayout.LayoutParams(0,dp(48),1f);setOnClickListener{expr.append(when(k){"÷"->"/";"×"->"*";"−"->"-";"√"->"sqrt("; "π"->"pi";else->k})}})} })
        }
        root.addView(button("Очистить"){expr.setText("")})
        card("История вычислений")
        root.addView(text(sp.getString("calc_history","Пока пусто") ?: "Пока пусто",14f))
        root.addView(button("Очистить историю"){sp.edit().remove("calc_history").apply();showCalculator()})
    }
    private fun showNotes() {
        shell("ЗАМЕТКИ")
        val edit=EditText(this).apply{hint="Твои заметки...";minLines=8;gravity=Gravity.TOP;setTextColor(Color.WHITE);setHintTextColor(0xFF8998AD.toInt());setText(sp.getString("notes",""))}
        root.addView(edit)
        root.addView(button("Сохранить заметку"){sp.edit().putString("notes",edit.text.toString()).apply();Toast.makeText(this,"Сохранено локально",Toast.LENGTH_SHORT).show()})
    }
    private fun showClipboard() {
        shell("БУФЕР ОБМЕНА")
        root.addView(text("Android ограничивает фоновое чтение чужого буфера. Поэтому история пополняется только по твоему нажатию кнопки ниже, когда приложение открыто.",14f))
        root.addView(button("Добавить текущий буфер") {
            val cm=getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val value=cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if(value.isNotBlank()) {
                val old=sp.getString("clip_history","") ?: ""
                sp.edit().putString("clip_history","${System.currentTimeMillis()}|$value\n$old".take(12000)).apply()
                showClipboard()
            } else Toast.makeText(this,"Буфер пуст",Toast.LENGTH_SHORT).show()
        })
        card("Сохранённое")
        root.addView(text(sp.getString("clip_history","История пока пуста") ?: "История пока пуста",14f))
        root.addView(button("Очистить историю"){sp.edit().remove("clip_history").apply();showClipboard()})
    }
    private fun showNotebook() {
        shell("РУКОПИСНЫЙ БЛОКНОТ")
        root.addView(text("Пиши пальцем или S Pen. Доступность давления зависит от того, какие данные стилуса передаёт Android.",13f).apply{setTextColor(0xFF9EADC2.toInt())})
        val paper=DrawingPad(this).apply { layoutParams=LinearLayout.LayoutParams(-1,dp(440)); background=GradientDrawable().apply{cornerRadius=dp(12).toFloat();setColor(Color.WHITE)} }
        root.addView(paper)
        root.addView(LinearLayout(this).apply{
            addView(button("Ластик"){paper.erase=true})
            addView(button("Перо"){paper.erase=false})
            addView(button("Очистить"){paper.clear()})
            addView(button("Сохранить"){paper.save();Toast.makeText(this@MainActivity,"Рисунок сохранён",Toast.LENGTH_SHORT).show()})
        })
        root.addView(button("Открыть сохранённую страницу"){paper.load()})
    }
}
private class DrawingPad(c:Context): View(c) {
    private val bmp=Bitmap.createBitmap(900,1200,Bitmap.Config.ARGB_8888)
    private val canvasBmp=Canvas(bmp)
    private val paint=Paint(3).apply{color=Color.BLACK;style=Paint.Style.STROKE;strokeWidth=4f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private var path=Path()
    var erase=false
    private var lastX=0f; private var lastY=0f
    init { canvasBmp.drawColor(Color.WHITE) }
    override fun onDraw(c:Canvas){c.drawColor(Color.WHITE);c.drawBitmap(bmp,null,Rect(0,0,width,height),null);c.drawPath(path,paint)}
    override fun onTouchEvent(e:android.view.MotionEvent):Boolean {
        val x=e.x*900f/width.coerceAtLeast(1); val y=e.y*1200f/height.coerceAtLeast(1)
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{path=Path();path.moveTo(x,y);lastX=x;lastY=y;return true}
            MotionEvent.ACTION_MOVE->{for(i in 0 until e.historySize) path.quadTo(lastX,lastY,(e.getHistoricalX(i)*900f/width+ x)/2,(e.getHistoricalY(i)*1200f/height+y)/2);path.quadTo(lastX,lastY,(lastX+x)/2,(lastY+y)/2);lastX=x;lastY=y;invalidate();return true}
            MotionEvent.ACTION_UP->{val p=Paint(paint);if(erase)p.strokeWidth=35f;canvasBmp.drawPath(path,p);path.reset();invalidate();return true}
        }
        return true
    }
    fun clear(){canvasBmp.drawColor(Color.WHITE);invalidate()}
    fun save(){File(context.filesDir,"nexus_note.png").outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)}}
    fun load(){val f=File(context.filesDir,"nexus_note.png");if(f.exists()){val b=BitmapFactory.decodeFile(f.absolutePath);canvasBmp.drawBitmap(b,0f,0f,null);invalidate()}}
}
private class ExpressionParser(private val s:String) {
    private var p=0
    fun parse():Double { val v=add(); skip(); require(p==s.length){"лишние символы"}; require(v.isFinite()){"нечисловой результат"};return v }
    private fun skip(){while(p<s.length&&s[p].isWhitespace())p++}
    private fun eat(c:Char):Boolean{skip();if(p<s.length&&s[p]==c){p++;return true};return false}
    private fun add():Double {var v=mul();while(true){v=when{eat('+')->v+mul();eat('-')->v-mul();else->return v}}}
    private fun mul():Double {var v=pow();while(true){v=when{eat('*')->v*pow();eat('/')->v/pow();else->return v}}}
    private fun pow():Double {var v=unary();if(eat('^'))v=Math.pow(v,pow());return v}
    private fun unary():Double {if(eat('+'))return unary();if(eat('-'))return -unary();return atom()}
    private fun atom():Double {
        skip()
        if(eat('(')){val v=add();require(eat(')')){"нет )"};return v}
        val start=p
        while(p<s.length&&(s[p].isDigit()||s[p]=='.'))p++
        if(p>start)return s.substring(start,p).toDouble()
        while(p<s.length&&s[p].isLetter())p++
        val name=s.substring(start,p).lowercase(Locale.ROOT)
        if(name=="pi")return Math.PI
        if(name=="e")return Math.E
        if(name.isNotEmpty()&&eat('(')){val a=add();require(eat(')')){"нет )"};return when(name){"sqrt"->sqrt(a);"sin"->sin(Math.toRadians(a));"cos"->cos(Math.toRadians(a));"tan"->tan(Math.toRadians(a));"ln"->ln(a);"log"->log10(a);else->error("неизвестная функция $name")}}
        error("ожидалось число")
    }
}
