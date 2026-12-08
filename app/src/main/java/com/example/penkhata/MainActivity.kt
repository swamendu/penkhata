package com.example.penkhata

import android.app.Activity
import kotlin.math.abs
import android.content.Context
import android.content.ActivityNotFoundException
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.viewinterop.AndroidView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// True while a file picker we opened is in flight. The app goes to the background for
// it, and locking then would replace the screen holding the pending result.
var pickerInFlight by mutableStateOf(false)

const val APP_VERSION = "9.83 · P4.3b"

data class InvItem(val desc: String, val serial: String, val hsn: String, val qty: Double, val rate: Double, val unit: String, val taxRate: Double, val discount: Double = 0.0,
                   val brand: String = "", val cls: String = "",
                   // a phone taken in trade: this is the buyback, and tax falls only on the margin
                   val marginCost: Double = 0.0)
val InvItemListSaver: Saver<List<InvItem>, String> = Saver(
    save = { list -> list.joinToString("\u0002") { "${it.desc}\u0001${it.serial}\u0001${it.hsn}\u0001${it.qty}\u0001${it.rate}\u0001${it.unit}\u0001${it.taxRate}\u0001${it.discount}\u0001${it.brand}\u0001${it.cls}\u0001${it.marginCost}" } },
    restore = { s ->
        if(s.isEmpty()) emptyList() else s.split("\u0002").mapNotNull { row ->
            val f = row.split("\u0001")
            if(f.size < 7) null else InvItem(f[0], f[1], f[2], f[3].toDoubleOrNull() ?: 0.0, f[4].toDoubleOrNull() ?: 0.0, f[5], f[6].toDoubleOrNull() ?: 18.0,
                if(f.size > 7) f[7].toDoubleOrNull() ?: 0.0 else 0.0, f.getOrNull(8) ?: "", f.getOrNull(9) ?: "",
                f.getOrNull(10)?.toDoubleOrNull() ?: 0.0)
        }
    }
)
data class StockEntry(val id: Long, val model: String, val imei: String, val hsn: String,
                      val cost: Double, val mrp: Double, val qty: Int, val supplier: String, val addedOn: String,
                      val brand: String = "", val cls: String = "", val variant: String = "")
// A stock line can hold several IMEIs (one per handset), stored newline-separated.
fun StockEntry.imeiList(): List<String> =
    imei.split("\n", ",", " ").map{ it.trim() }.filter{ it.isNotBlank() }.distinct()
fun StockEntry.imeiLabel(): String {
    val l = imeiList()
    if(l.isEmpty()) return ""
    return "IMEI: " + l.take(3).joinToString(", ") + (if(l.size > 3) "  +${l.size - 3} more" else "")
}
data class LedgerEntry(val id: Long, val date: String, val party: String, val type: String, val amount: Double, val desc: String)

data class SellerInfo(val name: String, val addr: String, val phone: String, val email: String, val landmark: String,
                      val pincode: String, val gst: String, val bank: String, val ifsc: String, val juris: String,
                      val upi: String, val state: String)
data class BuyerInfo(val name: String, val addr1: String, val addr2: String, val landmark: String,
                     val pincode: String, val phone: String, val gst: String, val state: String)
data class BillCalc(
    val gross: Double, val itemDiscount: Double, val billDiscount: Double,
    val taxable: Double, val cgst: Double, val sgst: Double, val igst: Double, val totalTax: Double,
    val roundOff: Double, val grand: Double, val exchange: Double, val discountDivisor: Boolean,
    val cash: Double, val upi: Double, val card: Double, val paid: Double, val balance: Double,
    val interState: Boolean,
    val financed: Double = 0.0,
    // the buyback inside a margin-scheme sale: part of the price, not part of the taxable value
    val marginBuyback: Double = 0.0
)

// Single place where a bill is added up, so the screen and the PDF can never disagree.
// Rates are tax-inclusive: each line is split into taxable value and tax, item discount is
// applied before the split, and IGST replaces CGST+SGST when the buyer's state differs.
// A discount percentage can mean two different things, and the shop decides which:
//   divisor = true  -> the price is (1 + d%) of the discounted value, so divide  (25,000 / 1.03)
//   divisor = false -> d% off the price, so multiply                              (25,000 x 0.97)
fun discountDivisor(prefs: android.content.SharedPreferences): Boolean = prefBool(prefs, "discDivisor", true)
fun netAfterDiscount(gross: Double, discPct: Double, divisor: Boolean): Double {
    val d = discPct.coerceIn(0.0, 100.0)
    if(d == 0.0) return gross
    val raw = if(divisor) gross / (1 + d / 100.0) else gross * (1 - d / 100.0)
    // 79,999 at 4% is 76,922.115 - rounding down would quietly cost the shop 12 paise
    // on every bill, so the discounted price rounds up to the rupee: 76,923.
    return Math.ceil(raw - 0.000000001)
}
fun discountAmount(gross: Double, discPct: Double, divisor: Boolean): Double =
    gross - netAfterDiscount(gross, discPct, divisor)

fun computeBill(items: List<InvItem>, billDiscount: Double, exchange: Double, cash: Double, upi: Double, card: Double,
                sellerState: String, buyerState: String, divisor: Boolean = true, financed: Double = 0.0): BillCalc {
    var gross = 0.0; var itemDisc = 0.0; var taxable = 0.0; var tax = 0.0; var buyback = 0.0
    for(it in items) {
        val g = it.qty * it.rate
        val net = netAfterDiscount(g, it.discount, divisor)
        val d = g - net
        val tr = it.taxRate.coerceIn(0.0, 100.0)
        if(it.marginCost > 0.004) {
            // a phone taken in trade: tax falls on the margin alone, and only when it is positive.
            // The buyback is part of what the customer pays but is not part of the taxable value.
            val bb = it.marginCost.coerceAtMost(net)
            val marginInc = (net - bb).coerceAtLeast(0.0)
            val base = marginInc / (1 + tr / 100.0)
            buyback += bb
            gross += g; itemDisc += d; taxable += base; tax += (marginInc - base)
        } else {
            val base = net / (1 + tr / 100.0)
            gross += g; itemDisc += d; taxable += base; tax += (net - base)
        }
    }
    val bd = billDiscount.coerceIn(0.0, taxable + tax)
    // The bill discount is spread over taxable value and tax in proportion, so the
    // printed rows add up: Gross - Discount = Taxable Value + CGST + SGST.
    val netBeforeBillDisc = taxable + tax
    val keepFactor = if(netBeforeBillDisc > 0.0) (netBeforeBillDisc - bd) / netBeforeBillDisc else 0.0
    val taxableAfter = taxable * keepFactor
    val taxAfter = tax * keepFactor
    val beforeRound = taxableAfter + taxAfter
    val rounded = Math.round(beforeRound).toDouble()
    val roundOff = rounded - beforeRound
    val paid = cash + upi + card
    val interState = sellerState.isNotBlank() && buyerState.isNotBlank() && sellerState.trim() != buyerState.trim()
    val grand = rounded - exchange
    return BillCalc(gross, itemDisc, bd, taxableAfter, 
        if(interState) 0.0 else taxAfter / 2, if(interState) 0.0 else taxAfter / 2, if(interState) taxAfter else 0.0, taxAfter,
        roundOff, grand, exchange, divisor, cash, upi, card, paid, grand - paid - financed.coerceAtLeast(0.0), interState,
        financed.coerceAtLeast(0.0), buyback)
}

fun fmt(v: Double): String = String.format("%.2f", v)

// Indian financial year label, e.g. "25-26" for bills dated after 1 April 2025.
fun fyLabel(): String {
    val c = Calendar.getInstance()
    val start = if(c.get(Calendar.MONTH) + 1 >= 4) c.get(Calendar.YEAR) else c.get(Calendar.YEAR) - 1
    return String.format("%02d-%02d", start % 100, (start + 1) % 100)
}

// ---------------------------------------------------------------- crash log
// The shop has no PC to run adb on, so the app keeps the last crash itself and
// shows it in Settings. That is the only way a stack trace reaches me.
fun crashLogFile(ctx: Context): File = File(ctx.filesDir, "last_crash.txt")
fun installCrashLogger(ctx: Context) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        try {
            val text = StringBuilder()
            text.append("When: ").append(SimpleDateFormat("dd-MMM-yyyy HH:mm:ss", Locale.ENGLISH).format(Date())).append("\n")
            text.append("Version: ").append(APP_VERSION).append("\n")
            text.append("Thread: ").append(thread.name).append("\n\n")
            text.append(android.util.Log.getStackTraceString(error))
            crashLogFile(ctx).writeText(text.toString().take(20000))
        } catch(e: Exception) { }
        previous?.uncaughtException(thread, error)
    }
}
fun readCrashLog(ctx: Context): String = try { if(crashLogFile(ctx).exists()) crashLogFile(ctx).readText() else "" } catch(e: Exception) { "" }
fun clearCrashLog(ctx: Context) { try { crashLogFile(ctx).delete() } catch(e: Exception) { } }

// Two gates that are not warnings. Below these thresholds a bill saves; above them it cannot,
// because the invoice would be short of a particular the law requires.
//   Rule 46(e): an unregistered buyer at fifty thousand or more needs name, address,
//               delivery address, and the State with its code.
//   Rule 159:   any sale over two lakh, whatever the mode, needs the buyer's PAN or Form 97.
const val GATE_46E = 50000.0
const val GATE_159 = 200000.0

// A bill that demanded a PAN but did not keep it leaves the CA with nothing to check.
fun recordPan(ctx: Context, ms: Long, pan: String, form97: Boolean) {
    try {
        val cv = android.content.ContentValues()
        cv.put("bPan", pan.trim().uppercase(Locale.ENGLISH))
        cv.put("form97", if(form97) 1 else 0)
        db(ctx).writableDatabase.update("bills", cv, "ms=?", arrayOf(ms.toString()))
    } catch(e: Exception) { noteLoadError("pan record", e) }
}

fun panLooksValid(pan: String): Boolean =
    pan.trim().uppercase(Locale.ENGLISH).matches(Regex("[A-Z]{5}[0-9]{4}[A-Z]"))

// Empty means the bill may proceed. Each entry is a sentence to put in front of the counter.
fun billGateProblems(taxable: Double, total: Double, buyerName: String, buyerAddr: String,
                     buyerState: String, buyerGst: String, pan: String, form97: Boolean): List<String> {
    val out = mutableListOf<String>()
    val unregistered = buyerGst.trim().isBlank()
    if(unregistered && taxable >= GATE_46E) {
        if(buyerName.trim().isBlank()) out.add("Rule 46(e): the buyer's name is needed above \u20b950,000 to an unregistered buyer.")
        if(buyerAddr.trim().isBlank()) out.add("Rule 46(e): the buyer's address is needed above \u20b950,000 to an unregistered buyer.")
        val st = buyerState.trim().filter { it.isDigit() }
        if(st.length != 2) out.add("Rule 46(e): the State code (two digits) is needed above \u20b950,000 to an unregistered buyer.")
    }
    if(total > GATE_159) {
        val hasPan = panLooksValid(pan)
        if(!hasPan && !form97) out.add("Rule 159: any sale over \u20b92,00,000 needs the buyer's PAN, or a Form 97 declaration where they have none.")
        else if(!hasPan && form97 && pan.trim().isNotBlank()) out.add("Rule 159: the PAN does not look like a PAN (AAAAA9999A). Clear it or correct it.")
    }
    return out
}

// The margin scheme on a second-hand phone. A phone taken in trade is not a normal purchase: the
// tax falls on the margin alone, and only when the margin is positive. A loss on one phone never
// offsets the profit on another.
//
// The margin is the sale price minus the buyback price, and both carry tax inside them. A repair
// bill for a new battery is a separate purchase with its own credit, so it is not part of this.
data class TradeIn(val id: Long, val imei: String, val model: String, val buyback: Double,
                   val sellerName: String, val sellerPhone: String, val condition: String,
                   val declaration: Boolean, val ms: Long, val resaleMs: Long, val resalePrice: Double)

// Returns the taxable margin and the tax on it. Both zero when the phone sold at or below cost.
fun marginTax(saleInclusive: Double, buybackInclusive: Double, ratePct: Double = 18.0): Pair<Double, Double> {
    val marginInclusive = saleInclusive - buybackInclusive
    if(marginInclusive <= 0.004) return 0.0 to 0.0
    val r = ratePct.coerceIn(0.0, 100.0)
    val taxable = marginInclusive * 100.0 / (100.0 + r)
    val tax = marginInclusive - taxable
    return Math.round(taxable * 100.0) / 100.0 to Math.round(tax * 100.0) / 100.0
}

// Section 186 of the Income-tax Act 2025. A person may not receive two lakh or more in cash for
// one event, one transaction, or one day. The penalty is a hundred per cent of the amount and it
// falls on the receiver, not the payer.
//
// It bites three ways, and only the first is obvious:
//   (a) a person in a day      - every cash rupee from that phone number today
//   (b) a single transaction   - one bill, however it is paid over time
//   (c) one event or occasion  - several bills for one purchase in a short window
//
// This is a warning, never a block. The dealer must always be able to bill.
const val CASH_LIMIT = 200000.0

data class CashGuard(val today: Double, val thisBill: Double, val total: Double,
                     val billsToday: Int, val level: Int)   // 0 fine, 1 approaching, 2 at or over

fun cashGuardFor(ctx: Context, phone: String, thisBillCash: Double): CashGuard {
    val p = phone.trim()
    if(p.length < 6) return CashGuard(0.0, thisBillCash, thisBillCash, 0,
        if(thisBillCash >= CASH_LIMIT) 2 else 0)
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
    val dayStart = cal.timeInMillis
    var today = 0.0; var bills = 0
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT IFNULL(cash,0) FROM bills WHERE bphone = ? AND ms >= ? AND IFNULL(cancelled,0) = 0 AND IFNULL(quote,0) = 0",
            arrayOf(p, dayStart.toString())).use { c ->
            while(c.moveToNext()) { today += c.getDouble(0); bills++ }
        }
    } catch(e: Exception) { noteLoadError("cash guard", e) }
    val total = today + thisBillCash
    val level = when {
        total >= CASH_LIMIT -> 2
        total >= CASH_LIMIT * 0.9 -> 1
        else -> 0
    }
    return CashGuard(today, thisBillCash, total, bills, level)
}

// ---------------------------------------------------------------- outlets and people
// The state the goods are delivered to. Tax follows this, not the buyer's registration state:
// a delivery out of Odisha is inter-state even when the buyer is registered in Odisha.
fun placeOfSupplyOf(buyerState: String, sellerState: String): String {
    val b = buyerState.trim().filter { it.isDigit() }.take(2)
    if(b.length == 2) return b
    val s = sellerState.trim().filter { it.isDigit() }.take(2)
    return if(s.length == 2) s else "21"
}

val STATE_NAMES = mapOf(
    "01" to "Jammu & Kashmir", "02" to "Himachal Pradesh", "03" to "Punjab", "04" to "Chandigarh",
    "05" to "Uttarakhand", "06" to "Haryana", "07" to "Delhi", "08" to "Rajasthan",
    "09" to "Uttar Pradesh", "10" to "Bihar", "11" to "Sikkim", "12" to "Arunachal Pradesh",
    "13" to "Nagaland", "14" to "Manipur", "15" to "Mizoram", "16" to "Tripura",
    "17" to "Meghalaya", "18" to "Assam", "19" to "West Bengal", "20" to "Jharkhand",
    "21" to "Odisha", "22" to "Chhattisgarh", "23" to "Madhya Pradesh", "24" to "Gujarat",
    "26" to "Dadra & Nagar Haveli and Daman & Diu", "27" to "Maharashtra", "29" to "Karnataka",
    "30" to "Goa", "31" to "Lakshadweep", "32" to "Kerala", "33" to "Tamil Nadu",
    "34" to "Puducherry", "35" to "Andaman & Nicobar Islands", "36" to "Telangana",
    "37" to "Andhra Pradesh", "38" to "Ladakh")

fun stateName(code: String): String = STATE_NAMES[code.trim()] ?: "State " + code

data class Branch(val code: String, val name: String, val address: String, val pincode: String,
                  val gstin: String, val phone: String, val state: String, val series: String, val nextSerial: Int,
                  // the two letters that begin every invoice number, and the month the counter is in
                  val invCode: String = "", val serialMonth: String = "")
data class Person(val id: Long, val name: String, val role: String, val branch: String, val phone: String, val active: Boolean)

// Single outlet is the common case and should look like it: one shop, one counter, no
// branch codes in the invoice number. Multi outlet switches the whole concept on.
// A restore used to write booleans back as strings, which made every getBoolean throw.
// This repairs a phone that was already damaged by one, and is harmless otherwise.
fun healPrefTypes(prefs: android.content.SharedPreferences) {
    try {
        val ed = prefs.edit()
        for((k, v) in prefs.all) {
            if(k == "appPin" || v == null) continue
            val raw = v.toString()
            if(raw.equals("true", true) || raw.equals("false", true)) ed.putBoolean(k, raw.equals("true", true))
            else if(k == "lockMinutes" || k == "nextInv" || k == "creditDays") raw.toIntOrNull()?.let { ed.putInt(k, it) }
        }
        ed.apply()
    } catch(e: Exception) { }
}

// Open a system file picker with our own small request code. No ActivityResultRegistry, so the
// "Can only use lower 16 bits for requestCode" crash cannot happen at all.
fun requestCameraPermission(ctx: Context) {
    val activity = ctx as? Activity ?: return
    try {
        androidx.core.app.ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.CAMERA), MainActivity.RC_CAMERA)
    } catch(e: Exception) { }
}
fun launchPicker(ctx: Context, intent: Intent, code: Int, onResult: (android.net.Uri?) -> Unit) {
    val activity = ctx as? Activity
    if(activity == null) { Toast.makeText(ctx, "Cannot open the file picker here", Toast.LENGTH_LONG).show(); return }
    MainActivity.pickers[code] = onResult
    try { activity.startActivityForResult(intent, code) }
    catch(e: Exception) {
        MainActivity.pickers.remove(code)
        Toast.makeText(ctx, "Could not open the file picker: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show()
    }
}
fun createDocIntent(mime: String, name: String): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type = mime; putExtra(Intent.EXTRA_TITLE, name)
    }
fun openDocIntent(vararg mimes: String): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_MIME_TYPES, mimes)
    }

// Firing a launcher before the screen is STARTED makes ActivityResultRegistry fall back to
// startActivityForResult, whose request code does not fit in 16 bits - and FragmentActivity throws
// "Can only use lower 16 bits for requestCode". So a launch waits until the screen is live.
fun launchWhenReady(owner: androidx.lifecycle.LifecycleOwner, action: () -> Unit) {
    if(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
        try { action() } catch(e: Exception) { }
    } else {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try { action() } catch(e: Exception) { }
        }, 300)
    }
}

// A preference can be the wrong type after a bad restore. Reading it must never crash.
fun prefBool(prefs: android.content.SharedPreferences, key: String, def: Boolean): Boolean =
    try { prefs.getBoolean(key, def) } catch(e: ClassCastException) {
        prefs.getString(key, null)?.equals("true", true) ?: def
    }
fun prefLong(prefs: android.content.SharedPreferences, key: String, def: Long): Long =
    try { prefs.getLong(key, def) } catch(e: Exception) {
        try { prefs.getString(key, null)?.toLongOrNull() ?: def } catch(e2: Exception) { def }
    }
fun prefInt(prefs: android.content.SharedPreferences, key: String, def: Int): Int =
    try { prefs.getInt(key, def) } catch(e: ClassCastException) {
        prefs.getString(key, null)?.toIntOrNull() ?: def
    }

fun isMultiOutlet(prefs: android.content.SharedPreferences): Boolean =
    prefBool(prefs, "multiOutlet", false)
fun askOutletMode(prefs: android.content.SharedPreferences): Boolean = !prefs.contains("multiOutlet")

fun loadBranches(ctx: Context): List<Branch> {
    val out = mutableListOf<Branch>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT code,name,address,pincode,gstin,phone,state,series,nextSerial,invCode,serialMonth FROM branches ORDER BY code", null).use { c ->
            while(c.moveToNext()) out.add(Branch(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getString(7) ?: "", c.getInt(8),
                c.getString(9) ?: "", c.getString(10) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}
fun saveBranch(ctx: Context, b: Branch) {
    val cv = android.content.ContentValues()
    cv.put("code", b.code); cv.put("name", b.name); cv.put("address", b.address); cv.put("pincode", b.pincode)
    cv.put("gstin", b.gstin); cv.put("phone", b.phone); cv.put("state", b.state); cv.put("series", b.series)
    cv.put("nextSerial", b.nextSerial)
    cv.put("invCode", b.invCode); cv.put("serialMonth", b.serialMonth)
    db(ctx).writableDatabase.insertWithOnConflict("branches", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
// First run on an existing install: make a branch out of whatever Settings already holds.
fun renameBranch(ctx: Context, oldCode: String, newCode: String) {
    try {
        val w = db(ctx).writableDatabase
        w.beginTransaction()
        try {
            val old = loadBranches(ctx).firstOrNull { it.code.equals(oldCode, true) } ?: return
            w.delete("branches", "code=?", arrayOf(old.code))
            saveBranch(ctx, old.copy(code = newCode))
            // anything billed under the old code keeps its printed number; only the outlet moves
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
    } catch(e: Exception) { }
}
fun ensureBranch(ctx: Context) {
    try {
        val p = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        val prefix = (p.getString("sPrefix", "") ?: "").trim()
        val known = loadBranches(ctx)
        if(known.isNotEmpty()) {
            // MAIN is a placeholder, never a real outlet: rename it in place when the firm
            // prefix is known, and remove any ghost left behind by an earlier repair
            val placeholder = known.filter { it.code.equals("MAIN", true) }
            if(prefix.isNotEmpty() && placeholder.isNotEmpty()) {
                val real = known.firstOrNull { !it.code.equals("MAIN", true) }
                if(real != null) placeholder.forEach { ghost ->
                    try { db(ctx).writableDatabase.delete("branches", "code=?", arrayOf(ghost.code)) } catch(e: Exception) { }
                }
                else renameBranch(ctx, "MAIN", prefix)
            } else if(placeholder.size > 1) {
                placeholder.drop(1).forEach { ghost ->
                    try { db(ctx).writableDatabase.delete("branches", "code=?", arrayOf(ghost.code)) } catch(e: Exception) { }
                }
            }
            return
        }
        val code = (p.getString("sPrefix", "") ?: "").trim().ifEmpty { "MAIN" }
        saveBranch(ctx, Branch(code, p.getString("sName", "") ?: "",
            listOf(p.getString("sAddr1", "") ?: "", p.getString("sAddr2", "") ?: "").filter { it.isNotBlank() }.joinToString(", "),
            p.getString("sPincode", "") ?: "", p.getString("sGst", "") ?: "", p.getString("sPhone", "") ?: "",
            p.getString("sState", "21") ?: "21", (p.getString("sPrefix", "") ?: "INV"), p.getInt("nextInv", 1)))
        if(loadPeople(ctx).isEmpty()) savePerson(ctx, Person(0, "Owner", "OWNER", code, p.getString("sPhone", "") ?: "", true))
    } catch(e: Exception) { }
}
fun loadPeople(ctx: Context): List<Person> {
    val out = mutableListOf<Person>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,name,role,branch,phone,active FROM people ORDER BY role, name", null).use { c ->
            while(c.moveToNext()) out.add(Person(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4) ?: "", c.getInt(5) != 0))
        }
    } catch(e: Exception) { }
    return out
}
fun savePerson(ctx: Context, p: Person) {
    val cv = android.content.ContentValues()
    if(p.id > 0) cv.put("id", p.id)
    cv.put("name", p.name); cv.put("role", p.role); cv.put("branch", p.branch); cv.put("phone", p.phone)
    cv.put("active", if(p.active) 1 else 0)
    db(ctx).writableDatabase.insertWithOnConflict("people", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
fun deletePerson(ctx: Context, id: Long) {
    try { db(ctx).writableDatabase.delete("people", "id=?", arrayOf(id.toString())) } catch(e: Exception) { }
}
fun ownerCount(ctx: Context): Int = loadPeople(ctx).count { it.role == "OWNER" }
fun renamePerson(ctx: Context, id: Long, name: String, role: String, phone: String) {
    try {
        val cv = android.content.ContentValues()
        cv.put("name", name); cv.put("role", role); cv.put("phone", phone)
        db(ctx).writableDatabase.update("people", cv, "id=?", arrayOf(id.toString()))
    } catch(e: Exception) { }
}
// ---------------------------------------------------------------- master data
data class Distributor(val id: Long, val name: String, val gstin: String, val phone: String, val address: String,
                       val creditLimit: Double, val creditDays: Int, val brands: String, val active: Boolean)
data class Product(val id: Long, val brand: String, val category: String, val model: String, val hsn: String,
                   val gstRate: Double, val mrp: Double, val warrantyMonths: Int, val serialised: Boolean)

// ---------------------------------------------------------------- purchases
data class PurchaseLine(val model: String, val brand: String, val category: String, val hsn: String,
                        val qty: Int, val cost: Double, val gstRate: Double, val serials: String)
data class Purchase(val ms: Long, val distributor: String, val invoiceNo: String, val date: String,
                    val taxable: Double, val gst: Double, val total: Double, val creditDays: Int, val note: String,
                    val lines: List<PurchaseLine>)

fun purchaseTaxable(lines: List<PurchaseLine>): Double = lines.sumOf { it.qty * it.cost }
fun purchaseGst(lines: List<PurchaseLine>): Double = lines.sumOf { it.qty * it.cost * it.gstRate / 100.0 }

// One distributor bill in: records the purchase, its lines, any new products, and the
// stock it brings - each serial becoming an individual, traceable unit.
fun savePurchase(ctx: Context, p: Purchase): Boolean {
    if(p.lines.isEmpty()) return false
    return try {
        val w = db(ctx).writableDatabase
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        w.beginTransaction()
        try {
            val cv = android.content.ContentValues()
            cv.put("ms", p.ms); cv.put("distributor", p.distributor); cv.put("invoiceNo", p.invoiceNo)
            cv.put("date", p.date); cv.put("branch", activeBranchCode(prefs))
            cv.put("taxable", p.taxable); cv.put("gst", p.gst); cv.put("total", p.total)
            cv.put("creditDays", p.creditDays); cv.put("note", p.note)
            w.insertWithOnConflict("purchases", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            w.delete("purchase_lines", "ms=?", arrayOf(p.ms.toString()))
            for(l in p.lines) {
                val lv = android.content.ContentValues()
                lv.put("ms", p.ms); lv.put("model", l.model); lv.put("brand", l.brand); lv.put("category", l.category)
                lv.put("hsn", l.hsn); lv.put("qty", l.qty); lv.put("cost", l.cost); lv.put("gstRate", l.gstRate)
                lv.put("serials", l.serials)
                w.insert("purchase_lines", null, lv)
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }

        val stock = loadStock(ctx).toMutableList()
        val known = loadProducts(ctx).toMutableList()
        var added = 0
        for(l in p.lines) {
            val serials = l.serials.split("\n", ",", " ").map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val units = if(serials.isNotEmpty()) serials.size else l.qty
            if(units > 0) {
                stock.add(StockEntry(System.currentTimeMillis() + added, l.model, serials.joinToString("\n"), l.hsn,
                    l.cost, 0.0, units, p.distributor, p.date, l.brand, l.category))
                added++
            }
            if(known.none { it.brand.equals(l.brand, true) && it.model.equals(l.model, true) }) {
                saveProduct(ctx, Product(0, l.brand, l.category, l.model, l.hsn, l.gstRate, 0.0, 12, serials.isNotEmpty()))
                known.add(Product(0, l.brand, l.category, l.model, l.hsn, l.gstRate, 0.0, 12, serials.isNotEmpty()))
            }
        }
        if(added > 0) saveStock(ctx, stock)
        true
    } catch(e: Exception) { false }
}
fun loadPurchases(ctx: Context): List<Purchase> {
    val out = mutableListOf<Purchase>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT ms,distributor,invoiceNo,date,taxable,gst,total,creditDays,note FROM purchases ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) out.add(Purchase(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getInt(7), c.getString(8) ?: "", emptyList()))
        }
    } catch(e: Exception) { }
    return out
}

// ---------------------------------------------------------------- stock audit
data class AuditLine(val stockId: Long, val model: String, val brand: String, val bookQty: Int, val countedQty: Int,
                     val cost: Double, val missingSerials: String)
data class StockAudit(val ms: Long, val date: String, val countedBy: String, val note: String,
                      val bookUnits: Int, val countedUnits: Int, val varianceUnits: Int,
                      val bookValue: Double, val varianceValue: Double, val lines: List<AuditLine>)

// A physical count: what the book says, what the shelf says, and the difference.
// The stock is corrected to the counted figure, and the audit keeps the reason.
fun saveAudit(ctx: Context, a: StockAudit): Boolean {
    return try {
        val w = db(ctx).writableDatabase
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        w.beginTransaction()
        try {
            val cv = android.content.ContentValues()
            cv.put("ms", a.ms); cv.put("date", a.date); cv.put("branch", activeBranchCode(prefs))
            cv.put("countedBy", a.countedBy); cv.put("note", a.note)
            cv.put("bookUnits", a.bookUnits); cv.put("countedUnits", a.countedUnits)
            cv.put("varianceUnits", a.varianceUnits); cv.put("bookValue", a.bookValue); cv.put("varianceValue", a.varianceValue)
            w.insertWithOnConflict("audits", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            w.delete("audit_lines", "ms=?", arrayOf(a.ms.toString()))
            for(l in a.lines) {
                val lv = android.content.ContentValues()
                lv.put("ms", a.ms); lv.put("stockId", l.stockId); lv.put("model", l.model); lv.put("brand", l.brand)
                lv.put("bookQty", l.bookQty); lv.put("countedQty", l.countedQty); lv.put("cost", l.cost)
                lv.put("missingSerials", l.missingSerials)
                w.insert("audit_lines", null, lv)
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        // bring the shelf and the book together
        val stock = loadStock(ctx).toMutableList()
        for(l in a.lines) {
            val idx = stock.indexOfFirst { it.id == l.stockId }
            if(idx >= 0 && stock[idx].qty != l.countedQty) {
                val e = stock[idx]
                val imeis = e.imeiList()
                val kept = if(imeis.size > l.countedQty) imeis.take(l.countedQty) else imeis
                stock[idx] = e.copy(qty = l.countedQty, imei = kept.joinToString("\n"))
            }
        }
        saveStock(ctx, stock)
        true
    } catch(e: Exception) { false }
}
fun loadAudits(ctx: Context): List<StockAudit> {
    val out = mutableListOf<StockAudit>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT ms,date,countedBy,note,bookUnits,countedUnits,varianceUnits,bookValue,varianceValue FROM audits ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) out.add(StockAudit(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getInt(4), c.getInt(5), c.getInt(6), c.getDouble(7), c.getDouble(8), emptyList()))
        }
    } catch(e: Exception) { }
    return out
}
fun loadAuditLines(ctx: Context, ms: Long): List<AuditLine> {
    val out = mutableListOf<AuditLine>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT stockId,model,brand,bookQty,countedQty,cost,missingSerials FROM audit_lines WHERE ms=?", arrayOf(ms.toString())).use { c ->
            while(c.moveToNext()) out.add(AuditLine(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3), c.getInt(4), c.getDouble(5), c.getString(6) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}

// ---------------------------------------------------------------- GRN
// A delivery challan is the atom: one paper, one brand, one unique number, one clock.
data class Grn(val id: Long, val no: String, val distributor: String, val brand: String, val date: String,
               val docType: String, val paperTotal: Double, val taxable: Double, val gst: Double, val total: Double,
               val creditDays: Int, val status: String)
data class GrnLine(val sku: String, val model: String, val variant: String, val category: String, val hsn: String,
                   val gstRate: Double, val units: Int, val price: Double, val identType: String)
data class SkuInfo(val sku: String, val brand: String, val category: String, val model: String, val variant: String,
                   val hsn: String, val gstRate: Double, val mrp: Double, val identType: String,
                   val modelCode: String = "",
                   val dp: Double = 0.0, val mop: Double = 0.0,
                   val cashPrice: Double = 0.0, val cardPrice: Double = 0.0, val financePrice: Double = 0.0)
data class StockUnit(val id: Long, val grnId: Long, val sku: String, val serial1: String, val serial2: String,
                     val cost: Double, val dateIn: String, val status: String)

// IMEI only for cellular goods; everything else is a serial; counted goods need neither.
fun identTypeFor(category: String): String = when(category.trim().lowercase()) {
    "mobile" -> "IMEI"
    "watch" -> "IMEI"
    "ac", "air conditioner" -> "SERIAL2"
    "earbuds", "accessories", "spare part", "service" -> "NONE"
    else -> "SERIAL"
}
fun needsIdent(t: String): Boolean = t != "NONE"
fun identLabel(t: String): String = when(t) {
    "IMEI" -> "IMEI (15 digits)"
    "SERIAL2" -> "Indoor serial, then outdoor (optional)"
    "SERIAL" -> "Serial number"
    else -> "No serial needed"
}
// ---------------------------------------------------------------- models and SKUs
// A model is maintained once; its SKUs hang under it. Galaxy F56 5G is the model,
// SM-E556B 8/128 and SM-E556B 8/256 are two SKUs of that same model.
data class Model(val id: Long, val brand: String, val category: String, val name: String)

fun loadModels(ctx: Context): List<Model> {
    val out = mutableListOf<Model>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,brand,category,name FROM models ORDER BY brand, name", null).use { c ->
            while(c.moveToNext()) out.add(Model(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}
fun findModel(ctx: Context, brand: String, name: String): Model? = try {
    db(ctx).readableDatabase.rawQuery("SELECT id,brand,category,name FROM models WHERE brand=? AND name=?",
        arrayOf(brand.trim().uppercase(), name.trim())).use { c ->
        if(c.moveToFirst()) Model(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "") else null
    }
} catch(e: Exception) { null }
fun saveModel(ctx: Context, m: Model): Long {
    return try {
        val existing = findModel(ctx, m.brand, m.name)
        if(existing != null) {
            val cv = android.content.ContentValues(); cv.put("category", m.category)
            db(ctx).writableDatabase.update("models", cv, "id=?", arrayOf(existing.id.toString()))
            existing.id
        } else {
            val cv = android.content.ContentValues()
            cv.put("brand", m.brand.trim().uppercase()); cv.put("category", m.category); cv.put("name", m.name.trim())
            db(ctx).writableDatabase.insertWithOnConflict("models", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
            findModel(ctx, m.brand, m.name)?.id ?: -1L
        }
    } catch(e: Exception) { -1L }
}
fun skuModelId(ctx: Context, sku: String): Long = try {
    db(ctx).readableDatabase.rawQuery("SELECT modelId FROM skus WHERE sku=?", arrayOf(sku)).use { if(it.moveToFirst()) it.getLong(0) else 0L }
} catch(e: Exception) { 0L }
fun skusForModel(ctx: Context, modelId: Long): List<SkuInfo> = loadSkus(ctx).filter { skuModelId(ctx, it.sku) == modelId }
fun deleteModel(ctx: Context, id: Long) {
    try {
        val w = db(ctx).writableDatabase
        w.delete("skus", "modelId=?", arrayOf(id.toString()))
        w.delete("models", "id=?", arrayOf(id.toString()))
    } catch(e: Exception) { }
}
// Give every existing SKU a model row, so nothing is orphaned by the new layer.
fun migrateModels(ctx: Context) {
    try {
        val w = db(ctx).writableDatabase
        val rows = mutableListOf<Triple<String, String, String>>()
        db(ctx).readableDatabase.rawQuery("SELECT sku,brand,category,model FROM skus WHERE modelId=0 AND model<>''", null).use { c ->
            while(c.moveToNext()) rows.add(Triple(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: ""))
        }
        for((sku, brand, category) in rows) {
            val modelName = try {
                db(ctx).readableDatabase.rawQuery("SELECT model FROM skus WHERE sku=?", arrayOf(sku)).use { if(it.moveToFirst()) it.getString(0) ?: "" else "" }
            } catch(e: Exception) { "" }
            if(modelName.isBlank()) continue
            var m = findModel(ctx, brand, modelName)
            if(m == null) {
                val cv = android.content.ContentValues()
                cv.put("brand", brand.uppercase()); cv.put("category", category); cv.put("name", modelName)
                w.insertWithOnConflict("models", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
                m = findModel(ctx, brand, modelName)
            }
            if(m != null) {
                val cv = android.content.ContentValues(); cv.put("modelId", m.id)
                w.update("skus", cv, "sku=?", arrayOf(sku))
            }
        }
    } catch(e: Exception) { }
}

fun loadSkus(ctx: Context): List<SkuInfo> {
    val out = mutableListOf<SkuInfo>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT sku,brand,category,model,variant,hsn,gstRate,mrp,identType,IFNULL(modelCode,'')," +
            "IFNULL(dp,0),IFNULL(mop,0),IFNULL(cashPrice,0),IFNULL(cardPrice,0),IFNULL(financePrice,0) FROM skus ORDER BY model, variant", null).use { c ->
            while(c.moveToNext()) out.add(SkuInfo(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "",
                c.getString(3) ?: "", c.getString(4) ?: "", c.getString(5) ?: "", c.getDouble(6), c.getDouble(7), c.getString(8) ?: "SERIAL",
                c.getString(9) ?: "", c.getDouble(10), c.getDouble(11), c.getDouble(12), c.getDouble(13), c.getDouble(14)))
        }
    } catch(e: Exception) { }
    return out
}
fun findSku(ctx: Context, sku: String): SkuInfo? = try {
    db(ctx).readableDatabase.rawQuery("SELECT sku,brand,category,model,variant,hsn,gstRate,mrp,identType,IFNULL(modelCode,'')," +
        "IFNULL(dp,0),IFNULL(mop,0),IFNULL(cashPrice,0),IFNULL(cardPrice,0),IFNULL(financePrice,0) FROM skus WHERE sku=?", arrayOf(sku.trim())).use { c ->
        if(c.moveToFirst()) SkuInfo(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
            c.getString(4) ?: "", c.getString(5) ?: "", c.getDouble(6), c.getDouble(7), c.getString(8) ?: "SERIAL",
            c.getString(9) ?: "", c.getDouble(10), c.getDouble(11), c.getDouble(12), c.getDouble(13), c.getDouble(14)) else null
    }
} catch(e: Exception) { null }
// The prices a model carries, from whatever price list was imported. Empty when none has been.
fun skuPricesFor(ctx: Context, model: String, variant: String): List<Pair<String, Double>> {
    return try {
        val k = loadSkus(ctx).firstOrNull { it.model.equals(model, true) && it.variant.equals(variant, true) } ?: return emptyList()
        listOf("CASH" to k.cashPrice, "CARD" to k.cardPrice, "FINANCE" to k.financePrice, "MOP" to k.mop)
    } catch(e: Exception) { emptyList() }
}

fun saveSku(ctx: Context, k: SkuInfo): String? {
    val cv = android.content.ContentValues()
    cv.put("sku", k.sku); cv.put("brand", k.brand); cv.put("category", k.category); cv.put("model", k.model)
    cv.put("variant", k.variant); cv.put("hsn", k.hsn); cv.put("gstRate", k.gstRate); cv.put("mrp", k.mrp)
    cv.put("identType", k.identType)
    cv.put("modelCode", k.modelCode.trim().uppercase())
    return try {
        // every SKU hangs under a model, created the first time that model is seen
        cv.put("modelId", saveModel(ctx, Model(0, k.brand, k.category, k.model)))
        db(ctx).writableDatabase.insertWithOnConflict("skus", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        null
    } catch(e: Exception) { e.message ?: e.javaClass.simpleName }
}
fun loadGrns(ctx: Context): List<Grn> {
    val out = mutableListOf<Grn>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,no,distributor,brand,date,docType,paperTotal,taxable,gst,total,creditDays,status FROM grn ORDER BY createdAt DESC", null).use { c ->
            while(c.moveToNext()) out.add(Grn(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getString(5) ?: "", c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9),
                c.getInt(10), c.getString(11) ?: "PENDING"))
        }
    } catch(e: Exception) { }
    return out
}
fun grnExists(ctx: Context, distributor: String, brand: String, no: String): Boolean = try {
    db(ctx).readableDatabase.rawQuery("SELECT 1 FROM grn WHERE distributor=? AND brand=? AND no=?",
        arrayOf(distributor, brand, no.trim())).use { it.moveToFirst() }
} catch(e: Exception) { false }
fun unitsForGrn(ctx: Context, grnId: Long): List<StockUnit> {
    val out = mutableListOf<StockUnit>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,grnId,sku,serial1,serial2,cost,dateIn,status FROM units WHERE grnId=? ORDER BY id", arrayOf(grnId.toString())).use { c ->
            while(c.moveToNext()) out.add(StockUnit(c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getDouble(5), c.getString(6) ?: "", c.getString(7) ?: "PENDING"))
        }
    } catch(e: Exception) { }
    return out
}
fun pendingUnitCount(ctx: Context, grnId: Long): Int = try {
    db(ctx).readableDatabase.rawQuery("SELECT COUNT(*) FROM units WHERE grnId=? AND status='PENDING'", arrayOf(grnId.toString())).use { if(it.moveToFirst()) it.getInt(0) else 0 }
} catch(e: Exception) { 0 }
fun grnLines(ctx: Context, grnId: Long): List<Pair<Long, GrnLine>> {
    val out = mutableListOf<Pair<Long, GrnLine>>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,sku,model,variant,category,hsn,gstRate,units,price,identType FROM grn_lines WHERE grnId=? ORDER BY id", arrayOf(grnId.toString())).use { c ->
            while(c.moveToNext()) out.add(c.getLong(0) to GrnLine(c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getString(5) ?: "", c.getDouble(6), c.getInt(7), c.getDouble(8), c.getString(9) ?: "SERIAL"))
        }
    } catch(e: Exception) { }
    return out
}

// Pass one: record the challan and its lines. Counted goods become stock at once;
// serialised goods wait as PENDING units, which is what keeps them unbillable.
fun saveGrn(ctx: Context, g: Grn, lines: List<GrnLine>): Long {
    if(lines.isEmpty()) return -1
    return try {
        val w = db(ctx).writableDatabase
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        var grnId = -1L
        w.beginTransaction()
        try {
            val cv = android.content.ContentValues()
            cv.put("no", g.no.trim()); cv.put("distributor", g.distributor); cv.put("brand", g.brand); cv.put("date", g.date)
            cv.put("docType", g.docType); cv.put("paperTotal", g.paperTotal); cv.put("taxable", g.taxable)
            cv.put("gst", g.gst); cv.put("total", g.total); cv.put("creditDays", g.creditDays)
            cv.put("status", if(lines.any { needsIdent(it.identType) }) "PENDING" else "POSTED")
            cv.put("branch", activeBranchCode(prefs)); cv.put("createdAt", System.currentTimeMillis())
            grnId = w.insert("grn", null, cv)
            for(l in lines) {
                val lv = android.content.ContentValues()
                lv.put("grnId", grnId); lv.put("sku", l.sku); lv.put("model", l.model); lv.put("variant", l.variant)
                lv.put("category", l.category); lv.put("hsn", l.hsn); lv.put("gstRate", l.gstRate)
                lv.put("units", l.units); lv.put("price", l.price); lv.put("taxable", l.units * l.price)
                lv.put("identType", l.identType)
                val lineId = w.insert("grn_lines", null, lv)
                val status = if(needsIdent(l.identType)) "PENDING" else "POSTED"
                for(i in 1..l.units) {
                    w.execSQL("INSERT INTO units(grnId,lineId,sku,serial1,serial2,cost,dateIn,status) VALUES(?,?,?,'','',?,?,?)",
                        arrayOf(grnId, lineId, l.sku, l.price, g.date, status))
                }
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        // the opening GRN documents stock that is already in hand, so it must not add it again
        if(g.no.trim().uppercase() != "OPENING") postCountedUnits(ctx, grnId)
        grnId
    } catch(e: Exception) { -1 }
}
// Counted lines have no serials, so their units go into stock immediately.
fun postCountedUnits(ctx: Context, grnId: Long) {
    try {
        val g = loadGrns(ctx).firstOrNull { it.id == grnId } ?: return
        val counted = grnLines(ctx, grnId).filter { !needsIdent(it.second.identType) }
        if(counted.isEmpty()) return
        val stock = loadStock(ctx).toMutableList()
        for((_, l) in counted) {
            val existing = stock.indexOfFirst { it.model.equals(l.model, true) && it.brand.equals(g.brand, true) && it.cost == l.price }
            if(existing >= 0) stock[existing] = stock[existing].copy(qty = stock[existing].qty + l.units)
            else stock.add(StockEntry(System.currentTimeMillis() + stock.size, l.model, "", l.hsn, l.price, skuMrp(ctx, l.sku),
                l.units, g.distributor, g.date, g.brand, l.category, l.variant))
        }
        saveStock(ctx, stock)
    } catch(e: Exception) { }
}
// Indian grouping, because a lakh should read as a lakh.
fun inr(v: Double): String {
    val neg = v < 0
    val whole = Math.abs(Math.round(v)).toString()
    val sb = StringBuilder()
    if(whole.length <= 3) sb.append(whole)
    else {
        sb.append(whole.substring(0, whole.length - 3))
        var i = whole.length - 3
        val head = sb.toString()
        val parts = mutableListOf<String>()
        var h = head
        while(h.length > 2) { parts.add(0, h.substring(h.length - 2)); h = h.substring(0, h.length - 2) }
        if(h.isNotEmpty()) parts.add(0, h)
        sb.setLength(0); sb.append(parts.joinToString(",")); sb.append(",").append(whole.substring(whole.length - 3))
    }
    return (if(neg) "-" else "") + sb.toString()
}

// What a variant means depends on the category: RAM and storage for a phone, screen size for
// a TV, tonnage for an AC. The label is the only thing that changes; the value is the paper's.
fun variantLabel(category: String): String = when(category.trim().lowercase()) {
    "mobile" -> "Variant - RAM / Storage"
    "watch" -> "Variant - size / connectivity"
    "tv" -> "Variant - screen size"
    "ac", "air conditioner" -> "Variant - tonnage / star"
    "refrigerator" -> "Variant - capacity (litres)"
    "washing machine" -> "Variant - capacity (kg)"
    "audio", "earbuds", "accessories", "spare part" -> "Variant - colour or model code"
    else -> "Variant"
}

// "GALAXY A56 5G 12/256" was one string; it is really a model and a variant.
// Split the trailing variant off, once, and overwrite the old names.
val VARIANT_PATTERNS = listOf(
    Regex("""^(.+?)\s+(\d{1,2}\s*/\s*\d{2,4})$"""),
    Regex("""^(.+?)\s+(\d{2,4}\s*(?:GB|TB))$"""),
    Regex("""^(.+?)\s+(\d{2,3}\s*(?:inch|INCH|"))$"""),
    Regex("""^(.+?)\s+(\d(?:\.\d)?\s*(?:T|Ton|ton))$"""),
    Regex("""^(.+?)\s+(\d{2,3}\s*(?:L|ltr|litre|Litre))$"""),
    Regex("""^(.+?)\s+(\d{1,2}(?:\.\d)?\s*(?:kg|KG|Kg))$""")
)

fun splitVariantOf(name: String): Pair<String, String>? {
    for(rx in VARIANT_PATTERNS) {
        val m = rx.find(name.trim()) ?: continue
        val base = m.groupValues[1].trim()
        val tail = m.groupValues[2].trim()
        if(base.length >= 3 && tail.isNotEmpty()) return base to tail
    }
    return null
}

// Runs once. Overwrites the model names in the master, the SKUs, the stock and the GRN lines,
// so that a variant is a field rather than part of a name.
fun splitVariantsOnce(ctx: Context): Int {
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    if(prefBool(prefs, "variantSplitDone", false)) return -1
    var changed = 0
    try {
        val w = db(ctx).writableDatabase
        w.beginTransaction()
        try {
            // SKUs: model name loses the trailing variant, and the variant field gains it
            w.rawQuery("SELECT rowid, model, variant FROM skus", null).use { c ->
                while(c.moveToNext()) {
                    val id = c.getLong(0); val model = c.getString(1) ?: ""; val variant = c.getString(2) ?: ""
                    val split = splitVariantOf(model) ?: continue
                    val newVariant = if(variant.isBlank()) split.second else variant
                    w.execSQL("UPDATE skus SET model=?, variant=? WHERE rowid=?", arrayOf(split.first, newVariant, id))
                    changed++
                }
            }
            // models: the same name, minus the variant. A name that already exists is dropped.
            val seen = mutableSetOf<String>()
            w.rawQuery("SELECT id, brand, name FROM models", null).use { c ->
                while(c.moveToNext()) {
                    val id = c.getLong(0); val brand = c.getString(1) ?: ""; val name = c.getString(2) ?: ""
                    val split = splitVariantOf(name) ?: continue
                    val key = (brand + "|" + split.first).uppercase()
                    if(seen.contains(key)) { w.execSQL("DELETE FROM models WHERE id=?", arrayOf(id)) }
                    else {
                        w.execSQL("UPDATE models SET name=? WHERE id=?", arrayOf(split.first, id))
                        seen.add(key)
                    }
                    changed++
                }
            }
            // stock and the GRN lines carry the model as text: rewrite it the same way
            w.rawQuery("SELECT id, model FROM stock", null).use { c ->
                while(c.moveToNext()) {
                    val id = c.getLong(0); val model = c.getString(1) ?: ""
                    val split = splitVariantOf(model) ?: continue
                    w.execSQL("UPDATE stock SET model=? WHERE id=?", arrayOf(split.first, id))
                    changed++
                }
            }
            w.rawQuery("SELECT id, model FROM grn_lines", null).use { c ->
                while(c.moveToNext()) {
                    val id = c.getLong(0); val model = c.getString(1) ?: ""
                    val split = splitVariantOf(model) ?: continue
                    w.execSQL("UPDATE grn_lines SET model=? WHERE id=?", arrayOf(split.first, id))
                    changed++
                }
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        prefs.edit().putBoolean("variantSplitDone", true).apply()
    } catch(e: Exception) { return -2 }
    return changed
}

// The shelf price comes from the product master, so a unit is never born with MRP 0.
fun skuMrp(ctx: Context, sku: String): Double = try {
    loadSkus(ctx).firstOrNull { it.sku.equals(sku.trim(), true) }?.mrp ?: 0.0
} catch(e: Exception) { 0.0 }

// A pending receipt never touched stock, so it can simply go.
fun voidGrn(ctx: Context, grnId: Long): String? {
    return try {
        val g = loadGrns(ctx).firstOrNull { it.id == grnId } ?: return "That receipt is gone"
        if(g.status.equals("POSTED", true)) return "This receipt is posted - reverse it instead"
        val w = db(ctx).writableDatabase
        w.beginTransaction()
        try {
            w.delete("units", "grnId=?", arrayOf(grnId.toString()))
            w.delete("grn_lines", "grnId=?", arrayOf(grnId.toString()))
            w.delete("grn", "id=?", arrayOf(grnId.toString()))
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        null
    } catch(e: Exception) { e.message ?: "Could not void the receipt" }
}

// A posted receipt has already moved stock, so it is unwound, never deleted.
// Anything already sold blocks it: that unit sits on a customer's invoice.
fun reverseGrn(ctx: Context, grnId: Long, reason: String): String? {
    return try {
        val g = loadGrns(ctx).firstOrNull { it.id == grnId } ?: return "That receipt is gone"
        val units = unitsForGrn(ctx, grnId)
        val sold = units.count { it.status.equals("SOLD", true) }
        if(sold > 0) return sold.toString() + " unit(s) already sold - cancel the bill first"
        val lines = grnLines(ctx, grnId)
        val stock = loadStock(ctx).toMutableList()
        // serialised goods left stock rows carrying their serial: drop exactly those
        val serials = units.flatMap { listOf(it.serial1, it.serial2) }.filter { it.isNotBlank() }.toSet()
        if(serials.isNotEmpty()) stock.removeAll { e -> e.imeiList().any { it in serials } }
        // counted goods sit in one aggregate row: take the quantity back out
        lines.filter { !needsIdent(it.second.identType) }.forEach { pair ->
            val l = pair.second
            val idx = stock.indexOfFirst { it.model.equals(l.model, true) && it.brand.equals(g.brand, true) && it.cost == l.price }
            if(idx >= 0) {
                val left = stock[idx].qty - l.units
                if(left <= 0) stock.removeAt(idx) else stock[idx] = stock[idx].copy(qty = left)
            }
        }
        saveStock(ctx, stock)
        val w = db(ctx).writableDatabase
        w.beginTransaction()
        try {
            w.delete("units", "grnId=?", arrayOf(grnId.toString()))
            w.execSQL("UPDATE grn SET status='REVERSED', reversal=?, reversedAt=? WHERE id=?",
                arrayOf(reason, System.currentTimeMillis(), grnId.toString()))
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        null
    } catch(e: Exception) { e.message ?: "Could not reverse the receipt" }
}

// Damage, a count error, a unit returned to the distributor: a movement with a reason,
// never a silent edit of the quantity.
fun adjustStock(ctx: Context, entry: StockEntry, delta: Int, reason: String): String? {
    return try {
        val stock = loadStock(ctx).toMutableList()
        val idx = stock.indexOfFirst { it.id == entry.id }
        if(idx < 0) return "That stock row is gone"
        val left = stock[idx].qty + delta
        if(left <= 0) stock.removeAt(idx) else stock[idx] = stock[idx].copy(qty = left)
        saveStock(ctx, stock)
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        val cv = android.content.ContentValues()
        cv.put("ms", System.currentTimeMillis()); cv.put("model", entry.model); cv.put("brand", entry.brand)
        cv.put("delta", delta); cv.put("reason", reason); cv.put("by", activePerson(prefs))
        cv.put("branch", activeBranchCode(prefs))
        db(ctx).writableDatabase.insert("stock_adjust", null, cv)
        null
    } catch(e: Exception) { e.message ?: "Could not adjust stock" }
}

// Pass two: record serials for one line, then post those units into stock.
fun saveSerials(ctx: Context, grnId: Long, lineId: Long, serials: List<Pair<String, String>>): Int {
    return try {
        val w = db(ctx).writableDatabase
        val line = grnLines(ctx, grnId).firstOrNull { it.first == lineId }?.second ?: return 0
        val linePending = unitsForGrn(ctx, grnId).filter { it.status == "PENDING" && it.sku == line.sku }
        var done = 0
        for((idx, s) in serials.withIndex()) {
            if(s.first.isBlank()) continue
            val target = linePending.getOrNull(idx) ?: break
            val cv = android.content.ContentValues()
            cv.put("serial1", s.first.trim()); cv.put("serial2", s.second.trim()); cv.put("status", "POSTED")
            w.update("units", cv, "id=?", arrayOf(target.id.toString()))
            done++
        }
        val stillPending = pendingUnitCount(ctx, grnId)
        w.execSQL("UPDATE grn SET status=? WHERE id=?", arrayOf(if(stillPending == 0) "POSTED" else "PENDING", grnId))
        postUnitsToStock(ctx, grnId)
        done
    } catch(e: Exception) { 0 }
}
// Every POSTED unit becomes a stock row of quantity one, so billing finds it by serial.
fun postUnitsToStock(ctx: Context, grnId: Long) {
    try {
        val g = loadGrns(ctx).firstOrNull { it.id == grnId } ?: return
        val lines = grnLines(ctx, grnId).associate { it.second.sku to it.second }
        val stock = loadStock(ctx).toMutableList()
        var changed = false
        db(ctx).readableDatabase.rawQuery(
            "SELECT id,sku,serial1,serial2,cost,dateIn FROM units WHERE grnId=? AND status='POSTED'",
            arrayOf(grnId.toString())).use { c ->
            while(c.moveToNext()) {
                val sku = c.getString(1) ?: ""; val s1 = c.getString(2) ?: ""
                val s2 = c.getString(3) ?: ""; val cost = c.getDouble(4); val dateIn = c.getString(5) ?: ""
                if(s1.isBlank()) continue
                val already = stock.any { it.imeiList().contains(s1) || (s2.isNotBlank() && it.imeiList().contains(s2)) }
                if(already) continue
                val line = lines[sku]
                val mrpOf = skuMrp(ctx, sku)
                stock.add(StockEntry(System.currentTimeMillis() + stock.size, line?.model ?: sku,
                    if(s2.isBlank()) s1 else s1 + "\n" + s2, line?.hsn ?: "", cost, mrpOf, 1,
                    g.distributor, dateIn, g.brand, line?.category ?: "", line?.variant ?: ""))
                changed = true
            }
        }
        if(changed) saveStock(ctx, stock)
    } catch(e: Exception) { }
}
// Opening GRN: whatever stock existed before challans gets a home of its own.
fun openingGrn(ctx: Context) {
    try {
        if(loadGrns(ctx).isNotEmpty()) return
        val stock = loadStock(ctx)
        if(stock.isEmpty()) return
        val taxable = stock.sumOf { it.cost * it.qty }
        val g = Grn(0, "OPENING", "Opening stock", "", SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date()),
            "Opening", taxable, taxable, 0.0, taxable, 0, "POSTED")
        val lines = stock.map { e ->
            GrnLine(e.model, e.model, "", if(e.cls.isBlank()) "Mobile" else e.cls, e.hsn, 18.0, e.qty, e.cost, "NONE")
        }
        val id = saveGrn(ctx, g, lines)
        if(id > 0) db(ctx).writableDatabase.execSQL("UPDATE grn SET status='POSTED' WHERE id=?", arrayOf(id))
    } catch(e: Exception) { }
}
fun pendingIdentCount(ctx: Context): Int = try {
    db(ctx).readableDatabase.rawQuery("SELECT COUNT(*) FROM units WHERE status='PENDING'", null).use { if(it.moveToFirst()) it.getInt(0) else 0 }
} catch(e: Exception) { 0 }

// ---------------------------------------------------------------- distributor coverage
// A distributor is a brand's channel. He may hold several brands, and within a brand
// only some categories - Samsung mobiles through one distributor, Samsung appliances
// through another. This is what decides which brand and category a challan may use.
fun loadCoverage(ctx: Context, distributor: String): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT brand,categories FROM dist_brands WHERE distributor=? ORDER BY brand",
            arrayOf(distributor)).use { c -> while(c.moveToNext()) out.add((c.getString(0) ?: "") to (c.getString(1) ?: "")) }
    } catch(e: Exception) { }
    return out
}
fun saveCoverage(ctx: Context, distributor: String, brand: String, categories: List<String>) {
    try {
        val cv = android.content.ContentValues()
        cv.put("distributor", distributor); cv.put("brand", brand)
        cv.put("categories", categories.joinToString(","))
        db(ctx).writableDatabase.insertWithOnConflict("dist_brands", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    } catch(e: Exception) { }
}
fun deleteCoverage(ctx: Context, distributor: String, brand: String) {
    try { db(ctx).writableDatabase.delete("dist_brands", "distributor=? AND brand=?", arrayOf(distributor, brand)) } catch(e: Exception) { }
}
// Brands this distributor may supply. Empty means nothing has been set up yet.
fun brandsForDistributor(ctx: Context, distributor: String): List<String> = loadCoverage(ctx, distributor).map { it.first }
fun categoriesForDistributor(ctx: Context, distributor: String, brand: String): List<String> {
    val row = loadCoverage(ctx, distributor).firstOrNull { it.first.equals(brand, true) } ?: return emptyList()
    return row.second.split(",").map { it.trim() }.filter { it.isNotBlank() }
}

fun loadBrands(ctx: Context): List<String> {
    val out = mutableListOf<String>()
    try { db(ctx).readableDatabase.rawQuery("SELECT name FROM brands ORDER BY name", null).use { c -> while(c.moveToNext()) out.add(c.getString(0) ?: "") } } catch(e: Exception) { }
    return out
}
// Returns true when added, false when it was already there (in any case).
fun addBrand(ctx: Context, name: String): Boolean {
    val n = name.trim().uppercase(); if(n.isBlank()) return false
    return try {
        val exists = loadBrands(ctx).any { it.equals(n, true) }
        if(exists) false else {
            db(ctx).writableDatabase.execSQL("INSERT OR IGNORE INTO brands(name) VALUES(?)", arrayOf(n)); true
        }
    } catch(e: Exception) { false }
}
fun deleteBrand(ctx: Context, name: String) {
    try { db(ctx).writableDatabase.delete("brands", "name=?", arrayOf(name)) } catch(e: Exception) { }
}
fun loadCategories(ctx: Context): List<String> {
    val out = mutableListOf<String>()
    try { db(ctx).readableDatabase.rawQuery("SELECT name FROM categories ORDER BY name", null).use { c -> while(c.moveToNext()) out.add(c.getString(0) ?: "") } } catch(e: Exception) { }
    return out
}
fun addCategory(ctx: Context, name: String): Boolean {
    val n = name.trim(); if(n.isBlank()) return false
    return try {
        val exists = loadCategories(ctx).any { it.equals(n, true) }
        if(exists) false else {
            db(ctx).writableDatabase.execSQL("INSERT OR IGNORE INTO categories(name) VALUES(?)", arrayOf(n)); true
        }
    } catch(e: Exception) { false }
}
fun deleteCategory(ctx: Context, name: String) {
    try { db(ctx).writableDatabase.delete("categories", "name=?", arrayOf(name)) } catch(e: Exception) { }
}
fun loadDistributors(ctx: Context): List<Distributor> {
    val out = mutableListOf<Distributor>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,name,gstin,phone,address,creditLimit,creditDays,brands,active FROM distributors ORDER BY name", null).use { c ->
            while(c.moveToNext()) out.add(Distributor(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getDouble(5), c.getInt(6), c.getString(7) ?: "", c.getInt(8) != 0))
        }
    } catch(e: Exception) { }
    return out
}
fun saveDistributor(ctx: Context, d: Distributor) {
    val cv = android.content.ContentValues()
    if(d.id > 0) cv.put("id", d.id)
    cv.put("name", d.name); cv.put("gstin", d.gstin); cv.put("phone", d.phone); cv.put("address", d.address)
    cv.put("creditLimit", d.creditLimit); cv.put("creditDays", d.creditDays); cv.put("brands", d.brands)
    cv.put("active", if(d.active) 1 else 0)
    db(ctx).writableDatabase.insertWithOnConflict("distributors", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
fun deleteDistributor(ctx: Context, id: Long) {
    try { db(ctx).writableDatabase.delete("distributors", "id=?", arrayOf(id.toString())) } catch(e: Exception) { }
}
fun loadProducts(ctx: Context): List<Product> {
    val out = mutableListOf<Product>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,brand,category,model,hsn,gstRate,mrp,warrantyMonths,serialised FROM products ORDER BY brand, model", null).use { c ->
            while(c.moveToNext()) out.add(Product(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getDouble(5), c.getDouble(6), c.getInt(7), c.getInt(8) != 0))
        }
    } catch(e: Exception) { }
    return out
}
fun saveProduct(ctx: Context, p: Product) {
    val cv = android.content.ContentValues()
    if(p.id > 0) cv.put("id", p.id)
    cv.put("brand", p.brand); cv.put("category", p.category); cv.put("model", p.model); cv.put("hsn", p.hsn)
    cv.put("gstRate", p.gstRate); cv.put("mrp", p.mrp); cv.put("warrantyMonths", p.warrantyMonths)
    cv.put("serialised", if(p.serialised) 1 else 0)
    db(ctx).writableDatabase.insertWithOnConflict("products", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
// Seed once: the categories this shop sells and the brands it is likely to meet.
fun seedMasterData(ctx: Context) {
    try {
        val cats = listOf("Mobile","AC","TV","Refrigerator","Washing Machine","Inverter","Air Purifier","Water Purifier",
            "Audio","Camera","Watch","Earbuds","Accessories","Spare Part","Service")
        val brands = listOf("SAMSUNG","LG","SONY","PANASONIC","WHIRLPOOL","GODREJ","HAIER","BOSCH","IFB","VOLTAS","BLUE STAR",
            "HITACHI","DAIKIN","LLOYD","MIDEA","ONIDA","SHARP","PHILIPS","BAJAJ","HAVELLS","CROMPTON","ORIENT","V-GUARD",
            "LUMINOUS","MICROTEK","EXIDE","AMARON","XIAOMI","REALME","ONEPLUS","OPPO","VIVO","IQOO","MOTOROLA","NOKIA",
            "NOTHING","TECNO","INFINIX","ITEL","LAVA","APPLE","GOOGLE","ASUS","HP","DELL","LENOVO","ACER","CANON","NIKON",
            "GOPRO","JBL","BOAT","MARSHALL","SENNHEISER","NOISE","FIRE-BOLTT","AMAZFIT","GARMIN","TITAN","FASTRACK","CASIO",
            "SANDISK","KINGSTON","TRANSCEND","PORTRONICS","AMBRANE","KENT","AQUAGUARD","PUREIT","LIVPURE","ATOMBERG","USHA",
            "SYMPHONY","KENSTAR")
        db(ctx).writableDatabase.beginTransaction()
        try {
            for(c in cats) db(ctx).writableDatabase.execSQL("INSERT OR IGNORE INTO categories(name) VALUES(?)", arrayOf(c))
            for(b in brands) db(ctx).writableDatabase.execSQL("INSERT OR IGNORE INTO brands(name) VALUES(?)", arrayOf(b))
            db(ctx).writableDatabase.setTransactionSuccessful()
        } finally { db(ctx).writableDatabase.endTransaction() }
    } catch(e: Exception) { }
}

fun activeBranchCode(prefs: android.content.SharedPreferences): String = prefs.getString("activeBranch", "") ?: ""
fun activePerson(prefs: android.content.SharedPreferences): String = prefs.getString("activePerson", "Owner") ?: "Owner"
fun activeRole(prefs: android.content.SharedPreferences): String = prefs.getString("activeRole", "OWNER") ?: "OWNER"

// Rule 46(b): a consecutive serial, at most sixteen characters, unique for the financial year.
// XX/2627/0412/001 - the outlet, the year, the day and month, then a counter that restarts monthly.
// That is 2+1+4+1+4+1+3 = 16 exactly, which is why the counter cannot grow a fourth digit.
fun invoiceCodeOf(b: Branch, prefs: android.content.SharedPreferences): String {
    val chosen = b.invCode.uppercase(Locale.ENGLISH).filter { it in 'A'..'Z' }
    if(chosen.length == 2) return chosen
    // nothing chosen yet: suggest the initials, and let the owner change them in Settings
    val src = b.name.trim().ifBlank { (prefs.getString("sName", "") ?: "").trim() }
    val words = src.split(' ', ',', '-', '&', '.').map { it.trim() }.filter { it.isNotBlank() }
    val letters = (if(words.size >= 2) "" + words[0].first() + words[1].first()
                   else words.joinToString("").filter { it.isLetter() }.take(2))
        .uppercase(Locale.ENGLISH).filter { it in 'A'..'Z' }
    return if(letters.length == 2) letters else "IN"
}

// The counter resets with the date it is printed beside. The column is still called serialMonth
// from when it held a month; it holds YYMMDD now.
fun serialDayKey(): String {
    val c = Calendar.getInstance()
    return String.format("%02d%02d%02d", c.get(Calendar.YEAR) % 100, c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
}

// Three characters, so the number stays sixteen. Past 999 the third digit becomes a letter rather
// than a fourth digit: 999 then A01. A fourth digit would make an illegal seventeen.
fun serialText(n: Int): String {
    if(n <= 999) return String.format("%03d", n)
    val k = n - 1000
    val letter = ('A'.code + (k / 99).coerceAtMost(25)).toChar()
    return "" + letter + String.format("%02d", (k % 99) + 1)
}

// Empty means the month's counter has run out. The caller must refuse to bill, not invent a number.
fun nextInvoiceNo(ctx: Context, prefs: android.content.SharedPreferences): String {
    val branches = loadBranches(ctx)
    val b = branches.firstOrNull { it.code == activeBranchCode(prefs) } ?: branches.firstOrNull()
    val fy4 = fyLabel().replace("-", "")
    val c = Calendar.getInstance()
    val ddmm = String.format("%02d%02d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1)
    val key = serialDayKey()
    val serial = if(b != null && b.serialMonth == key) b.nextSerial else 1
    val code2 = if(b != null) invoiceCodeOf(b, prefs) else "IN"
    return code2 + "/" + fy4 + "/" + ddmm + "/" + serialText(serial)
}

// How many bills have been issued today, so the screen can warn before the serial turns a corner.
fun currentSerialToday(ctx: Context, prefs: android.content.SharedPreferences): Int {
    val bl = loadBranches(ctx)
    val bb = bl.firstOrNull { it.code == activeBranchCode(prefs) } ?: bl.firstOrNull() ?: return 1
    return if(bb.serialMonth == serialDayKey()) bb.nextSerial else 1
}

// Table 13 of GSTR-1: the documents issued in a period, series by series. It can only be produced
// honestly if a cancelled number is kept and never handed out again.
data class DocSeries(val series: String, val first: String, val last: String, val total: Int, val cancelled: Int)

fun loadDocSeries(ctx: Context, fromMs: Long, toMs: Long): List<DocSeries> {
    val bySeries = LinkedHashMap<String, MutableList<Pair<String, Boolean>>>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT inv, IFNULL(cancelled,0) FROM bills WHERE ms >= ? AND ms < ? AND IFNULL(quote,0) = 0 ORDER BY inv",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) {
                val inv = (c.getString(0) ?: "").trim()
                if(inv.isBlank()) continue
                val series = inv.substringBeforeLast('/', inv)
                bySeries.getOrPut(series) { mutableListOf() }.add(inv to (c.getInt(1) != 0))
            }
        }
    } catch(e: Exception) { noteLoadError("table 13", e) }
    return bySeries.map { (series, rows) ->
        val numbers = rows.map { it.first }.sorted()
        DocSeries(series, numbers.firstOrNull() ?: "", numbers.lastOrNull() ?: "",
            rows.size, rows.count { it.second })
    }.sortedBy { it.series }
}

fun bumpInvoiceNo(ctx: Context, prefs: android.content.SharedPreferences) {
    try {
        val branches = loadBranches(ctx)
        val b = branches.firstOrNull { it.code == activeBranchCode(prefs) } ?: branches.firstOrNull() ?: return
        val key = serialDayKey()
        val next = if(b.serialMonth == key) b.nextSerial + 1 else 1
        saveBranch(ctx, b.copy(nextSerial = next, serialMonth = key))
    } catch(e: Exception) { noteLoadError("invoice number", e) }
}

// A schema statement that fails must not take the rest of the schema with it. The customers table
// was missing on a phone because one index ran before its table and the catch swallowed the block.
fun safeExec(db: android.database.sqlite.SQLiteDatabase, sql: String) {
    try { db.execSQL(sql) } catch(e: Exception) { }
}

class MainActivity : FragmentActivity() {
    companion object {
        // request codes below 65536: FragmentActivity refuses anything larger, and
        // ActivityResultRegistry hands out codes above that limit
        const val RC_RESTORE = 4201
        const val RC_BACKUP = 4202
        const val RC_BACKUP_ENC = 4203
        const val RC_XLSX = 4204
        const val RC_CSV = 4205
        const val RC_REGISTER = 4206
        const val RC_CAMERA = 4207
        const val RC_IMPORT = 4208
        const val RC_PRICE_LIST = 4211
        const val RC_GSTR1 = 4212
        const val RC_MERGE = 4213
        const val RC_XLSX_REPORT = 4209
        const val RC_BILLS_XLSX = 4210
        val pickers = mutableMapOf<Int, (android.net.Uri?) -> Unit>()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if(requestCode == RC_CAMERA && (grantResults.isEmpty() || grantResults[0] != android.content.pm.PackageManager.PERMISSION_GRANTED))
            android.widget.Toast.makeText(this, "Camera permission is needed to scan. Allow it in Settings.", android.widget.Toast.LENGTH_LONG).show()
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val handler = pickers.remove(requestCode) ?: return
        handler(if(resultCode == RESULT_OK) data?.data else null)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger(this)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF2E7D32))) {
            TextSize.load(getSharedPreferences("penkhata_data", android.content.Context.MODE_PRIVATE))
            TypeScale { MainAppScreen() }
        } }
    }
}

// ---------------------------------------------------------------- reading size
// The person reading decides the size, not the screen. A 6.7 inch phone and a 12 inch tablet
// need different layouts, but the same eyes: a 50-year-old at a counter needs larger type than
// any of them ship by default.
object TextSize {
    // "normal", "large", "xlarge"
    val scale = mutableStateOf(1.0f)

    fun load(prefs: android.content.SharedPreferences) {
        scale.value = when((prefs.getString("textSize", "normal") ?: "normal").lowercase()) {
            "large" -> 1.15f
            "xlarge" -> 1.32f
            else -> 1.0f
        }
    }

    fun set(prefs: android.content.SharedPreferences, key: String) {
        prefs.edit().putString("textSize", key).apply()
        scale.value = when(key.lowercase()) { "large" -> 1.15f; "xlarge" -> 1.32f; else -> 1.0f }
    }
}

// Scaling fontScale rather than 629 call sites: every sp in the app grows, nothing else moves.
@Composable
fun TypeScale(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val s = TextSize.scale.value
    CompositionLocalProvider(
        LocalDensity provides Density(density = base.density, fontScale = base.fontScale * s)
    ) { content() }
}

// ---------------------------------------------------------------- restore progress
// A 5,000 bill restore used to look like a freeze, because nothing moved on screen for a minute.
// Every phase now reports, and the bar is a real fraction: the file says how many rows it holds
// before the first one is written.
data class RestoreProgress(val step: String, val done: Int, val total: Int, val running: Boolean)

val restoreProgress = androidx.compose.runtime.mutableStateOf(RestoreProgress("", 0, 0, false))
private var restoreDoneRows = 0
private var restoreTotalRows = 1

// Rows are 85% of the work; the customer rebuild and the totals check are the rest. Without this
// the bar reached 100% and then sat there for twenty seconds while the rebuild ran.
fun restoreBegin(step: String, total: Int) {
    restoreDoneRows = 0
    restoreTotalRows = if(total < 1) 1 else total
    restoreProgress.value = RestoreProgress(step, 0, restoreTotalRows, true)
}
fun restorePhase(label: String, rowsDone: Int) {
    restoreDoneRows = rowsDone
    restoreProgress.value = RestoreProgress(label, rowsDone, restoreTotalRows, true)
}
fun restoreStep(step: String) {
    restoreProgress.value = RestoreProgress(step, restoreDoneRows, restoreTotalRows, true)
}
fun restoreTick(n: Int = 1) {
    restoreDoneRows += n
    // publishing every row would cost more than the insert it reports
    if(restoreDoneRows % 25 == 0 || restoreDoneRows >= restoreTotalRows)
        // the fraction is done/total, so rows are scaled down to leave the last 15% for the rebuild
        restoreProgress.value = RestoreProgress(restoreProgress.value.step,
            restoreDoneRows * 85 / 100, restoreTotalRows, true)
}
fun restoreEnd() { restoreProgress.value = RestoreProgress("", 0, 0, false) }

// A restore cannot be half done: a shop with some of its bills is worse than one with none.
@Composable
fun RestoreOverlay() {
    val p = restoreProgress.value
    if(!p.running) return
    val frac = if(p.total <= 0) 0f else (p.done.toFloat() / p.total).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
        Card(Modifier.fillMaxWidth(0.86f)) { Column(Modifier.padding(18.dp)) {
            Text("Restoring", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(p.step, fontSize = 12.sp, color = Color.Gray)
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = frac, modifier = Modifier.fillMaxWidth().height(10.dp),
                color = Color(0xFF2E7D32), trackColor = Color(0xFFE8EDE8))
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(if(p.total > 1) p.done.toString() + " of " + p.total else "", fontSize = 11.sp, color = Color.Gray)
                Text((frac * 100).toInt().toString() + "%", fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = Color(0xFF2E7D32))
            }
            Spacer(Modifier.height(10.dp))
            Text("Do not close the app. A half-restored shop is worse than an empty one.",
                fontSize = 11.sp, color = Color(0xFFB26A00))
        } }
    }
}

// ---------------------------------------------------------------- when a load fails, say so
// Every screen here reads the database inside a try/catch, because one bad row must not crash the
// app. The cost is that a query which fails looks exactly like a table with no rows - which is how
// "Supplier Payments is empty" and "Finance shows 0 loans" both looked like missing data.
// A loader records why it failed, and the screen prints it.
val loaderErrors = java.util.concurrent.ConcurrentHashMap<String, String>()

fun noteLoadError(where: String, e: Exception) {
    loaderErrors[where] = e.message ?: e.javaClass.simpleName
}
fun clearLoadError(where: String) { loaderErrors.remove(where) }

@Composable
fun LoadErrorNote(where: String, modifier: Modifier = Modifier) {
    val msg = loaderErrors[where] ?: return
    Text("\u26a0 Could not read the database: " + msg,
        fontSize = 11.sp, color = Color(0xFFB26A00), modifier = modifier.padding(vertical = 4.dp))
}

// A list that is still loading shows grey bars where the rows will be, so a screen never looks
// empty and then jumps. It is the difference between "nothing here" and "still reading".
@Composable
fun SkeletonRows(count: Int = 6, modifier: Modifier = Modifier) {
    Column(modifier) {
        repeat(count) {
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(0.55f).height(12.dp).background(Color(0x14000000)))
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth(0.35f).height(9.dp).background(Color(0x0F000000)))
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.width(64.dp).height(12.dp).background(Color(0x14000000)))
            }
            Divider(color = Color(0x0F000000))
        }
    }
}

// ---------------------------------------------------------------- data health, and the month a screen should open on
// A month-based screen that opens on an empty month looks broken. These two helpers fix that, and
// make the database itself visible - so "nothing shows" can be told apart from "nothing is there".
fun latestBillMs(ctx: Context): Long = try {
    db(ctx).readableDatabase.rawQuery(
        "SELECT MAX(ms) FROM bills WHERE IFNULL(cancelled,0)=0 AND IFNULL(quote,0)=0", null).use { c ->
        if(c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
    }
} catch(e: Exception) { 0L }

// how many months back the newest bill is: 0 = this month, -1 = last month
fun latestMonthOffset(ctx: Context): Int {
    val latest = latestBillMs(ctx)
    if(latest <= 0L) return 0
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = latest }
    return (then.get(Calendar.YEAR) - now.get(Calendar.YEAR)) * 12 +
           (then.get(Calendar.MONTH) - now.get(Calendar.MONTH))
}

// the tables a shop cannot re-enter by hand, in the order an owner would look for them
val HEALTH_TABLES = listOf("bills", "customers", "stock", "units", "grn", "grn_lines",
    "grn_payments", "skus", "models", "brands", "distributors", "schemes", "scheme_claims",
    "finance", "settlements", "ledger", "expenses", "audits", "price_drops")

fun dataHealth(ctx: Context): List<Pair<String, Int>> = HEALTH_TABLES.map { it to countRows(ctx, it) }

fun dbSizeBytes(ctx: Context): Long = try {
    ctx.getDatabasePath("penkhata.db").length()
} catch(e: Exception) { 0L }

// quick_check is the cheap integrity test; it reads every page without the full index verification
fun dbIntegrityOk(ctx: Context): Boolean = try {
    db(ctx).readableDatabase.rawQuery("PRAGMA quick_check", null).use { c ->
        c.moveToFirst() && (c.getString(0) ?: "").equals("ok", true)
    }
} catch(e: Exception) { false }

// ---------------------------------------------------------------- first run
// Nothing is asked over a half-made invoice. The app introduces itself, asks one question at a
// time, and then puts the shop in front of the screen it needs.
@Composable
fun OnboardingScreen(onDone: (multi: Boolean, dest: String) -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf("splash") }
    var multi by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1000)
        step = "outlet"
    }
    Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
        when(step) {
            "splash" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(96.dp).background(Color(0xFF2E7D32), androidx.compose.foundation.shape.RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) { Text("PK", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                Spacer(Modifier.height(12.dp))
                Text("PenKhata", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                Text("Billing, stock and customers", fontSize = 13.sp, color = Color.Gray)
            }
            "outlet" -> Column(Modifier.fillMaxWidth().padding(24.dp)) {
                Text("Is this one shop or several?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("This decides how invoice numbers are built, and whether the app shows outlets at all.",
                    fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(18.dp))
                Card(Modifier.fillMaxWidth().clickable { multi = false; step = "start" }) {
                    Column(Modifier.padding(14.dp)) {
                        Text("One shop", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("MOBMAN/26-27/00001 - your firm prefix, one counter, no branch codes.",
                            fontSize = 12.sp, color = Color.Gray)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Card(Modifier.fillMaxWidth().clickable { multi = true; step = "start" }) {
                    Column(Modifier.padding(14.dp)) {
                        Text("More than one shop", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("S11/SA2627/00001 - each outlet has its own code, series and counter.",
                            fontSize = 12.sp, color = Color.Gray)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("You can change this later under Settings -> Team.", fontSize = 11.sp, color = Color.Gray)
            }
            "start" -> Column(Modifier.fillMaxWidth().padding(24.dp)) {
                Text("Starting fresh, or bringing your data?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Both end up in Settings - one fills in your business details, the other opens the backup you already have.",
                    fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(18.dp))
                Card(Modifier.fillMaxWidth().clickable { onDone(multi, "business") }) {
                    Column(Modifier.padding(14.dp)) {
                        Text("This is a new shop", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Firm name, GSTIN, address and invoice prefix - then you are ready to bill.",
                            fontSize = 12.sp, color = Color.Gray)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Card(Modifier.fillMaxWidth().clickable { onDone(multi, "backup") }) {
                    Column(Modifier.padding(14.dp)) {
                        Text("I have a backup to restore", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Opens Backup & Restore. Your bills, stock and customers come back from the file.",
                            fontSize = 12.sp, color = Color.Gray)
                    }
                }
                Spacer(Modifier.height(14.dp))
                TextButton(onClick = { step = "outlet" }) { Text("BACK", fontSize = 12.sp) }
            }
        }
    }
}

// ---------------------------------------------------------------- app lock
// The PIN is never stored as typed: only a salted SHA-256 hash is kept.
fun sha256Hex(text: String): String {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    return md.digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
fun newSalt(): String {
    val b = ByteArray(16); java.security.SecureRandom().nextBytes(b)
    return b.joinToString("") { "%02x".format(it) }
}
fun pinMatches(prefs: android.content.SharedPreferences, typed: String): Boolean {
    val hash = prefs.getString("pinHash", "") ?: ""
    val salt = prefs.getString("pinSalt", "") ?: ""
    if(hash.isBlank()) return false
    return sha256Hex(salt + typed) == hash
}
fun storePin(prefs: android.content.SharedPreferences, pin: String) {
    if(pin.isBlank()) {
        prefs.edit().remove("pinHash").remove("pinSalt").remove("appPin").apply()
    } else {
        val salt = newSalt()
        prefs.edit().putString("pinSalt", salt).putString("pinHash", sha256Hex(salt + pin)).remove("appPin").apply()
    }
}
// An old build stored the PIN in the clear; hash it in place and drop the original.
fun migratePlainPin(prefs: android.content.SharedPreferences) {
    val plain = prefs.getString("appPin", "") ?: ""
    if(plain.isNotBlank() && (prefs.getString("pinHash", "") ?: "").isBlank()) storePin(prefs, plain)
    else if(plain.isNotBlank()) prefs.edit().remove("appPin").apply()
}
fun hasPin(prefs: android.content.SharedPreferences): Boolean = !(prefs.getString("pinHash", "") ?: "").isBlank()
fun biometricReady(ctx: Context): Boolean =
    BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
fun askBiometric(activity: FragmentActivity, onUnlocked: () -> Unit, onUsePin: () -> Unit) {
    try {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onUnlocked() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { onUsePin() }
            })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock PenKhata")
            .setSubtitle("Use your fingerprint")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build())
    } catch(e: Exception) { onUsePin() }
}

@Composable
fun MainAppScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    remember { migratePlainPin(prefs) }
    remember { healPrefTypes(prefs) }
    LaunchedEffect(Unit) {
        if(!prefBool(prefs, "customersRebuilt", false)) {
            val n = withContext(Dispatchers.IO) { rebuildCustomersFromBills(ctx); rebuildSalesDay(ctx) }
            prefs.edit().putBoolean("customersRebuilt", true).apply()
            if(n > 0) Toast.makeText(ctx, "Customers rebuilt from your bills: " + countRows(ctx, "customers"), Toast.LENGTH_LONG).show()
        }
    }
    // once a day, quietly, so a lost phone is not a lost shop
    LaunchedEffect(Unit) {
        val msg = withContext(Dispatchers.IO) { autoBackupIfDue(ctx) }
        if(msg != null && msg.startsWith("Automatic backup failed")) android.widget.Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }
    // one pass that turns "GALAXY A56 5G 12/256" into model + variant
    LaunchedEffect(Unit) {
        val moved = withContext(Dispatchers.IO) { splitVariantsOnce(ctx) }
        if(moved > 0) android.widget.Toast.makeText(ctx, "Stock master tidied: " + moved + " names split into model and variant", android.widget.Toast.LENGTH_LONG).show()
    }
    var hasPinState by remember { mutableStateOf(hasPin(prefs)) }
    var isLocked by remember { mutableStateOf(hasPin(prefs)) }
    var menuOpen by remember { mutableStateOf(false) }
    // lock again when the app goes to the background, not just on a cold start
    // FLAG_SECURE stops screenshots and screen recording. The owner may capture; a
    // manager, stock keeper or rep may not, so the shop's data cannot walk out as an image.
    val windowActivity = ctx as? Activity
    LaunchedEffect(activeRole(prefs), prefBool(prefs, "blockShots", true)) {
        try {
            if(windowActivity != null && prefBool(prefs, "blockShots", true) && activeRole(prefs) != "OWNER")
                windowActivity.window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else windowActivity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } catch(e: Exception) { }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    // -1 never, 0 immediately on leaving, otherwise minutes of grace
    val lockMinutes = remember { prefInt(prefs, "lockMinutes", 5) }
    var leftAt by remember { mutableStateOf(0L) }
    var lastTouch by remember { mutableStateOf(System.currentTimeMillis()) }
    DisposableEffect(lifecycleOwner, hasPinState, lockMinutes) {
        val obs = LifecycleEventObserver { _, event ->
            if(event == Lifecycle.Event.ON_STOP && hasPinState && !pickerInFlight) {
                leftAt = System.currentTimeMillis()
                if(lockMinutes == 0) isLocked = true
            }
            if(event == Lifecycle.Event.ON_START) {
                lastTouch = System.currentTimeMillis()
                if(hasPinState && lockMinutes > 0 && leftAt > 0 &&
                   System.currentTimeMillis() - leftAt >= lockMinutes * 60_000L) isLocked = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // the phone lying open on the counter locks itself after the same period
    LaunchedEffect(hasPinState, lockMinutes, isLocked) {
        while(true) {
            delay(20_000)
            if(hasPinState && !isLocked && lockMinutes > 0 && !pickerInFlight &&
               System.currentTimeMillis() - lastTouch >= lockMinutes * 60_000L) isLocked = true
        }
    }
    var currentScreen by remember { mutableStateOf("dashboard") }
    // bumped after a restore or a reset: every screen rebuilds and re-reads its data
    var dataVersion by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { importJsonIfNeeded(ctx); ensureBranch(ctx); seedMasterData(ctx); migrateCustomers(ctx); migrateModels(ctx); openingGrn(ctx) }
        dataVersion++
    }

    var showExit by remember { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }
    val exitScope = rememberCoroutineScope()
    // Back used to minimise silently; now it asks, and saves a backup on the way out.
    BackHandler(enabled = !isLocked) { showExit = true }
    if(showExit) AlertDialog(
        onDismissRequest = { showExit = false },
        title = { Text("Exit PenKhata?") },
        text = { Text("A backup is saved first, so nothing is lost. Bills, stock and settings stay on this phone.") },
        confirmButton = { TextButton(onClick = {
            if(!exiting) {
                exiting = true
                exitScope.launch {
                    val f = withContext(Dispatchers.IO) { autoBackup(ctx) }
                    exiting = false
                    showExit = false
                    Toast.makeText(ctx, if(f != null) "Backup saved: " + f.name else "Exit without backup (could not write it)", Toast.LENGTH_LONG).show()
                    (ctx as? android.app.Activity)?.finish()
                }
            }
        }) { Text(if(exiting) "SAVING..." else "SAVE & EXIT") } },
        dismissButton = { TextButton(onClick = { showExit = false }) { Text("CANCEL") } }
    )
    // a SharedPreferences change does not recompose anything, so the answer is held in
    // state; without this the modal stayed on screen and nothing could be tapped
    // first run: splash, then one question at a time, never over a half-made invoice
    var onboarded by remember { mutableStateOf(prefBool(prefs, "onboardingDone", false)) }
    var settingsStart by remember { mutableStateOf("business") }
    if(!onboarded) {
        OnboardingScreen { multi, dest ->
            prefs.edit().putBoolean("multiOutlet", multi).putBoolean("onboardingDone", true).apply()
            settingsStart = dest
            onboarded = true
            scope.launch { withContext(Dispatchers.IO) { ensureBranch(ctx) }; dataVersion++ }
            currentScreen = "settings"
        }
        return
    }
    if (isLocked) LoginScreen(prefs) { isLocked = false }
    else Scaffold(
    ) { p -> Box(Modifier.padding(p)) {
        Column(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while(true) {
                    val ev = awaitPointerEvent()
                    if(ev.changes.any { it.pressed }) lastTouch = System.currentTimeMillis()
                }
            }
        }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("\u2630", fontSize = 22.sp, modifier = Modifier.clickable { menuOpen = true }.padding(8.dp))
            Text(activeBranchCode(prefs).ifBlank { "PenKhata" }, fontSize = 13.sp, color = Color.Gray, modifier = Modifier.weight(1f))
            Text(activeRole(prefs), fontSize = 11.sp, color = Color.Gray)
        }
        Box(Modifier.weight(1f)) { key(dataVersion) { when(currentScreen) {
        "dashboard" -> InvoiceScreen(false)
        "ledger" -> LedgerScreen()
        "stock" -> StockScreen()
        "reports" -> GSTReportScreen()
        "history" -> BillsScreen()
        "customers" -> CrmScreen()
        "finance" -> FinanceScreen()
        "import" -> ImportScreen()
        "salesreport" -> SalesReportScreen()
        "schemes" -> SchemeScreen()
        "margin" -> MarginScreen()
        "supplierpay" -> SupplierPayScreen()
        "pricelist" -> PriceListScreen()
        "gst" -> GstScreen()
        else -> SettingsScreen(hasPin(prefs), onDataChanged = { dataVersion++ },
            onPinSave = { new -> storePin(prefs, new); hasPinState = hasPin(prefs) }, startTab = settingsStart)
            }}}
        }
        RestoreOverlay()
        if(menuOpen) Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { menuOpen = false }) {
            Card(Modifier.fillMaxWidth(0.8f).fillMaxHeight().background(Color.White)) { Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("MENU", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("\u2715", fontSize = 20.sp, modifier = Modifier.clickable { menuOpen = false }.padding(6.dp))
                }
                Divider(Modifier.padding(vertical = 8.dp))
                listOf(
                    "dashboard" to "Entry / Billing",
                    "ledger" to "Ledger",
                    "stock" to "Stock",
                    "reports" to "Reports",
                    "history" to "Bills",
                    "customers" to "Customers",
                    "finance" to "Finance",
                    "import" to "Import register",
                    "salesreport" to "Sales report",
                    "schemes" to "Schemes",
                    "margin" to "Margin",
                    "supplierpay" to "Supplier payments",
                    "pricelist" to "Price list",
                    "gst" to "GST returns",
                    "settings" to "Settings"
                ).forEach { (id, label) ->
                    Text(label, fontSize = 16.sp, modifier = Modifier.fillMaxWidth()
                        .clickable { currentScreen = id; menuOpen = false }
                        .padding(vertical = 10.dp))
                }
                Divider(Modifier.padding(vertical = 8.dp))
                Text("Acting as " + activePerson(prefs) + " (" + activeRole(prefs) + ")", fontSize = 12.sp, color = Color.Gray)
            }}
        }
    }}
}

// ---------------------------------------------------------------- BILLS
// Year -> month -> day, with the current month already open. Nothing is loaded until it is
// needed: the folders are counts and totals from one lean query, and a day's bills load when
// that day is opened.
@Composable
fun BillsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    var q by rememberSaveable { mutableStateOf("") }
    var includeCancelled by rememberSaveable { mutableStateOf(false) }
    var includeQuotes by rememberSaveable { mutableStateOf(false) }
    // the year, not all time: a shop with years of history should open on the year it is in
    var period by rememberSaveable { mutableStateOf("fy") }
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE) }
    var showFy by remember { mutableStateOf(false) }
    var fromTxt by rememberSaveable { mutableStateOf("") }
    var toTxt by rememberSaveable { mutableStateOf("") }
    var openMonth by remember { mutableStateOf<BillBucket?>(null) }
    var openDay by remember { mutableStateOf<BillBucket?>(null) }
    var sheetFor by remember { mutableStateOf<Long?>(null) }
    var billsOffReload by remember { mutableStateOf(0) }

    val thisMonth = remember {
        val c = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = c.timeInMillis; c.add(Calendar.MONTH, 1)
        start to c.timeInMillis
    }
    // everything, so the folder list can show every month the shop has
    val all by produceState(initialValue = emptyList<BillLite>(), reload, includeCancelled, includeQuotes) {
        value = withContext(Dispatchers.IO) { billsLite(ctx, 0L, System.currentTimeMillis() + 86400000L, includeCancelled, includeQuotes) }
    }
    // the period narrows what the folders and the export see; "all time" keeps the whole history
    val periodRange = remember(period, fromTxt, toTxt) {
        val cal = Calendar.getInstance()
        fun startOfMonth(offset: Int): Long = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, offset)
        }.timeInMillis
        when(period) {
            "month" -> startOfMonth(0) to startOfMonth(1)
            "last" -> startOfMonth(-1) to startOfMonth(0)
            "fy" -> {
                val y = cal.get(Calendar.YEAR)
                val fyStartYear = (activeFy(prefs).take(2).toIntOrNull()?.plus(2000)) ?: (if(cal.get(Calendar.MONTH) + 1 >= 4) y else y - 1)
                val from = Calendar.getInstance().apply {
                    set(Calendar.YEAR, fyStartYear); set(Calendar.MONTH, Calendar.APRIL); set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                val to = Calendar.getInstance().apply {
                    set(Calendar.YEAR, fyStartYear + 1); set(Calendar.MONTH, Calendar.APRIL); set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                from to to
            }
            "custom" -> {
                fun p(t: String): Long = try { SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).parse(t.trim())?.time ?: 0L } catch(e: Exception) { 0L }
                val f = p(fromTxt); val t2 = p(toTxt)
                if(f > 0 && t2 > 0) f to (t2 + 86400000L) else 0L to Long.MAX_VALUE
            }
            else -> 0L to Long.MAX_VALUE
        }
    }
    val inPeriod = remember(all, periodRange) { all.filter { it.ms >= periodRange.first && it.ms < periodRange.second } }
    val hits by produceState(initialValue = emptyList<BillLite>(), q, reload) {
        value = if(q.trim().length < 2) emptyList() else withContext(Dispatchers.IO) {
            billsLite(ctx, 0L, System.currentTimeMillis() + 86400000L, includeCancelled)
                .filter { r -> r.inv.contains(q.trim(), true) || r.buyer.contains(q.trim(), true) || r.date.contains(q.trim(), true) }
        }
    }
    val months = remember(inPeriod) { monthBuckets(inPeriod) }
    // the year heading and its months as one flat list, so each row is its own lazy item
    val monthRowsFlat = remember(months) {
        val out = mutableListOf<Pair<String, BillBucket?>>()
        var lastYear = ""
        for(m in months) {
            val year = m.key.substring(0, 4)
            if(year != lastYear) { lastYear = year; out.add(year to null) }
            out.add("" to m)
        }
        out
    }
    val monthRows = remember(all, openMonth) {
        openMonth?.let { m -> all.filter { it.ms >= m.startMs && it.ms < m.endMs } } ?: emptyList()
    }
    val days = remember(monthRows) { dayBuckets(monthRows) }
    val thisMonthRows = remember(inPeriod) { inPeriod.filter { it.ms >= thisMonth.first && it.ms < thisMonth.second } }
    val dueAll = remember(inPeriod) { inPeriod.sumOf { it.balance } }
    val cancelledCount = remember(inPeriod) { inPeriod.count { it.cancelled } }

    if(sheetFor != null) {
        BillSheet(sheetFor!!, onClose = { sheetFor = null }, onChanged = { reload++ })
    }

    if(openDay != null) {
        val day = openDay!!
        val rows = all.filter { it.ms >= day.startMs && it.ms < day.endMs }
        Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("\u2039", fontSize = 22.sp, modifier = Modifier.clickable { openDay = null }.padding(end = 8.dp))
                Column {
                    Text(day.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(rows.size.toString() + " bill(s)  \u00b7  \u20b9" + inr(day.total), fontSize = 12.sp, color = Color.Gray)
                }
            }
            Spacer(Modifier.height(8.dp))
            rows.forEach { r -> BillRowView(r) { sheetFor = r.ms } }
            Spacer(Modifier.height(40.dp))
        }
        return
    }

    if(openMonth != null) {
        val m = openMonth!!
        Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("\u2039", fontSize = 22.sp, modifier = Modifier.clickable { openMonth = null }.padding(end = 8.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(m.bills.toString() + " bills  \u00b7  \u20b9" + inr(m.total) +
                         (if(m.due > 0.5) "  \u00b7  due \u20b9" + inr(m.due) else ""), fontSize = 12.sp, color = Color.Gray)
                }
            }
            Spacer(Modifier.height(6.dp))
            Card(Modifier.fillMaxWidth().clickable { openDay = BillBucket(m.key, m.label + " (all)", m.bills, m.total, m.due, m.startMs, m.endMs) }) {
                Row(Modifier.padding(12.dp), Arrangement.SpaceBetween) {
                    Text("All bills this month", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(m.bills.toString() + "  \u00b7  \u20b9" + inr(m.total), fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            days.forEach { d ->
                Row(Modifier.fillMaxWidth().clickable { openDay = d }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("\u25b8", fontSize = 14.sp, color = Color(0xFF2E7D32), modifier = Modifier.padding(end = 8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(d.bills.toString() + (if(d.bills == 1) " bill" else " bills"), fontSize = 11.sp, color = Color.Gray)
                    }
                    Text("\u20b9" + inr(d.total), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Divider(color = Color(0x18000000))
            }
            Spacer(Modifier.height(40.dp))
        }
        return
    }

    // a lazy list, not a column: the month rows, the search hits and the folders all build only
    // when they are on screen. The tiles collapse from the list state, not from a scroll listener,
    // so a drag does not recompose the whole screen.
    val listState = rememberLazyListState()
    val collapsed = listState.firstVisibleItemIndex > 1 ||
        (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > 40)
    // read during composition, so tapping LATER actually recomposes it away
    val offDue = remember(billsOffReload) { offDeviceDue(ctx) }
    LazyColumn(Modifier.padding(14.dp), state = listState) {
        // once a week, one line: the copies on this phone do not survive losing it
        if(offDue) item {
            val days = offDeviceDaysAgo(ctx)
            Card(Modifier.fillMaxWidth().padding(bottom = 6.dp)) { Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("\u26a0", fontSize = 13.sp, color = Color(0xFFB26A00))
                Text(if(days < 0) "  No copy of this phone's data exists anywhere else."
                     else "  Last copy off this phone: " + days + " days ago.",
                    fontSize = 11.sp, color = Color(0xFFB26A00), modifier = Modifier.weight(1f))
                TextButton(onClick = { snoozeOffDevice(ctx); billsOffReload++ },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                    Text("LATER", fontSize = 10.sp)
                }
                TextButton(onClick = {
                    val name = "penkhata-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ENGLISH).format(Date())
                    launchPicker(ctx, createDocIntent("application/zip", "$name.zip"), MainActivity.RC_BACKUP) { uri ->
                        if(uri == null) return@launchPicker
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                try { ctx.contentResolver.openOutputStream(uri)?.use { it.write(backupPayload(ctx)) }; true }
                                catch(e: Exception) { false }
                            }
                            if(ok) {
                                ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE).edit()
                                    .putLong("lastOffDeviceMs", System.currentTimeMillis()).apply()
                                Toast.makeText(ctx, "Saved - that copy survives a lost phone", Toast.LENGTH_LONG).show()
                            } else Toast.makeText(ctx, "Could not write the file", Toast.LENGTH_LONG).show()
                            billsOffReload++
                        }
                    }
                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                    Text("SAVE", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }}
        }
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("BILLS", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(if(all.isEmpty()) "" else all.size.toString() + " bills", fontSize = 12.sp, color = Color.Gray)
            }
            if(!collapsed) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    CrmTile("This month", thisMonthRows.size.toString() + " \u00b7 \u20b9" + inr(thisMonthRows.sumOf { it.total }), Color(0xFF1A1A1A), Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    CrmTile("Outstanding", "\u20b9" + inr(dueAll), if(dueAll > 0.5) Color.Red else Color.Gray, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    CrmTile("Cancelled", cancelledCount.toString(), Color(0xFFB26A00), Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    CrmTile("Stored PDFs", storedPdfSize(ctx), Color(0xFF1A1A1A), Modifier.weight(1f))
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState())) {
                listOf("month" to "This month", "last" to "Last month", "fy" to ("FY " + activeFy(prefs)),
                       "custom" to "Dates", "all" to "All time").forEach { (id, label) ->
                    val on = period == id
                    OutlinedButton(onClick = { period = id }, modifier = Modifier.padding(end = 6.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(label, fontSize = 11.sp, maxLines = 1, color = if(on) Color.White else Color.Black)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Showing " + activeFy(prefs) + "  \u00b7  1 Apr to 31 Mar", fontSize = 11.sp, color = Color.Gray,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { showFy = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("CHANGE FY \u25be", fontSize = 11.sp, color = Color(0xFF2E7D32))
                }
            }
            if(showFy) AlertDialog(
                onDismissRequest = { showFy = false },
                title = { Text("Which year?") },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("The bills never move. This only changes the window the app looks through.",
                        fontSize = 11.sp, color = Color.Gray)
                    Spacer(Modifier.height(6.dp))
                    availableFys(ctx).forEach { fy ->
                        val on = activeFy(prefs) == fy
                        Row(Modifier.fillMaxWidth().clickable {
                            setActiveFy(prefs, fy); showFy = false; period = "fy"; reload++
                        }.background(if(on) Color(0xFFE8EDE8) else Color.Transparent)
                            .padding(vertical = 10.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if(on) "\u25cf" else "\u25cb", fontSize = 14.sp, color = Color(0xFF2E7D32),
                                modifier = Modifier.padding(end = 8.dp))
                            Text("FY " + fy, fontSize = 14.sp, fontWeight = if(on) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f))
                            Text("1 Apr 20" + fy.take(2) + " \u2013 31 Mar 20" + fy.takeLast(2), fontSize = 11.sp, color = Color.Gray)
                        }
                        Divider(color = Color(0x0F000000))
                    }
                } },
                confirmButton = { TextButton(onClick = { showFy = false }) { Text("CLOSE") } })
            if(period == "custom") Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                OutlinedTextField(fromTxt, { fromTxt = it }, label = { Text("From dd-mm-yyyy") }, modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(5.dp))
                OutlinedTextField(toTxt, { toTxt = it }, label = { Text("To dd-mm-yyyy") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            OutlinedTextField(q, { q = it }, label = { Text("Search invoice, buyer, date") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = includeCancelled, onCheckedChange = { includeCancelled = it })
                Text("Cancelled", fontSize = 12.sp)
                Spacer(Modifier.width(12.dp))
                Checkbox(checked = includeQuotes, onCheckedChange = { includeQuotes = it })
                Text("Quotes", fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    val intent = createDocIntent("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "Bills_" + SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).format(Date()) + ".xlsx")
                    launchPicker(ctx, intent, MainActivity.RC_BILLS_XLSX) { uri ->
                        if(uri == null) return@launchPicker
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                try {
                                    val data = mutableListOf<List<Any>>()
                                    data.add(listOf("Date", "Bill", "Buyer", "Phone", "Total", "Paid", "Balance", "Status"))
                                    inPeriod.sortedBy { it.ms }.forEach { r ->
                                        data.add(listOf(r.date, r.inv, r.buyer, r.phone, Math.round(r.total * 100.0) / 100.0,
                                            Math.round((r.total - r.balance) * 100.0) / 100.0, Math.round(r.balance * 100.0) / 100.0,
                                            if(r.cancelled) "CANCELLED" else if(r.quote) "QUOTE" else "BILL"))
                                    }
                                    data.add(emptyList())
                                    data.add(listOf("Bills", inPeriod.count { !it.quote && !it.cancelled },
                                        "Value", Math.round(inPeriod.filter { !it.quote && !it.cancelled }.sumOf { it.total } * 100.0) / 100.0,
                                        "Due", Math.round(inPeriod.sumOf { it.balance } * 100.0) / 100.0))
                                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(xlsxBytes(data, "Bills")) }
                                    true
                                } catch(e: Exception) { false }
                            }
                            Toast.makeText(ctx, if(ok) "Exported " + inPeriod.size + " bill(s)" else "Could not write the file", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("EXPORT", fontSize = 11.sp) }
            }
        }

        if(q.trim().length >= 2) {
            item { Text(hits.size.toString() + " result(s)", fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp)) }
            items(hits.take(200), key = { it.ms }) { r -> BillRowView(r) { sheetFor = r.ms } }
        } else if(months.isEmpty()) {
            item { Column(Modifier.padding(top = 12.dp)) {
                Text("No bills in this period.", fontSize = 13.sp, color = Color.Gray)
                Text("Change the period chips above, or make a bill - Billing is the first menu item.",
                    fontSize = 12.sp, color = Color.Gray)
            } }
        } else {
            items(monthRowsFlat.size) { idx ->
                val (year, m) = monthRowsFlat[idx]
                if(m == null) {
                    Text(year, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046),
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                } else {
                    val open = openMonth?.key == m.key
                    Row(Modifier.fillMaxWidth().clickable { openMonth = m }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if(open) "\u25be" else "\u25b8", fontSize = 14.sp, color = Color(0xFF2E7D32), modifier = Modifier.padding(end = 8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(m.bills.toString() + (if(m.bills == 1) " bill" else " bills"), fontSize = 11.sp, color = Color.Gray)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("\u20b9" + inr(m.total), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            if(m.due > 0.5) Text("due \u20b9" + inr(m.due), fontSize = 11.sp, color = Color.Red)
                        }
                    }
                    Divider(color = Color(0x18000000))
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
fun BillRowView(r: BillLite, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.inv.ifBlank { r.date }, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(r.buyer.ifBlank { "\u2014" } + "  \u00b7  " + r.date, fontSize = 11.sp, color = Color.Gray, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("\u20b9" + inr(r.total), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(if(r.cancelled) "CANCELLED" else if(r.balance > 0.5) "DUE \u20b9" + inr(r.balance) else "PAID",
                fontSize = 10.sp, fontWeight = FontWeight.Bold,
                color = if(r.cancelled) Color.Red else if(r.balance > 0.5) Color.Red else Color(0xFF2E7D32))
        }
        Text("\u203a", fontSize = 18.sp, color = Color.Gray, modifier = Modifier.padding(start = 6.dp))
    }
    Divider(color = Color(0x14000000))
}

fun storedPdfSize(ctx: Context): String {
    return try {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        val total = dir?.listFiles()?.filter { it.isFile && it.name.endsWith(".pdf") }?.sumOf { it.length() } ?: 0L
        if(total == 0L) "none" else fileSizeLabel(total)
    } catch(e: Exception) { "none" }
}

// The bill, opened: what was sold, how it was paid, and the two things you do with it.
@Composable
fun BillSheet(ms: Long, onClose: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    val detail by produceState(initialValue = null as BillDetail?, ms) {
        value = withContext(Dispatchers.IO) { billDetail(ctx, ms) }
    }

    if(confirmCancel) AlertDialog(
        onDismissRequest = { confirmCancel = false },
        title = { Text("Cancel this bill?") },
        text = { Column {
            Text((detail?.inv ?: "") + "  \u00b7  \u20b9" + inr(detail?.total ?: 0.0), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("The stock comes back, the number is voided, and the reason is kept.", fontSize = 12.sp, color = Color.Gray)
            // a bill already filed needs the other document, and the app should say which
            val dlText = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date(creditNoteDeadline(ms)))
            Text("If this bill is already in a filed return, cancel it only with a credit note - the correction window closes on " + dlText + ".",
                fontSize = 10.sp, color = Color(0xFFB26A00), modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(6.dp))
            listOf("Wrong entry", "Customer returned", "Duplicate bill", "Other").forEach { r ->
                OutlinedButton(onClick = { reason = r }, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(reason == r) Color(0xFF2E7D32) else Color.Transparent)) {
                    Text(r, fontSize = 12.sp, color = if(reason == r) Color.White else Color.Black)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                val r = reason.ifBlank { "Credit note" }
                scope.launch {
                    val cn = withContext(Dispatchers.IO) { createCreditNote(ctx, ms, r) }
                    confirmCancel = false
                    Toast.makeText(ctx, "Credit note " + cn + " issued. The bill stays; the note reverses it.", Toast.LENGTH_LONG).show()
                    onChanged(); onClose()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("ISSUE A CREDIT NOTE INSTEAD", fontSize = 12.sp, color = Color(0xFF1565C0)) }
        } },
        confirmButton = { TextButton(onClick = {
            if(reason.isBlank()) { Toast.makeText(ctx, "Pick a reason", Toast.LENGTH_SHORT).show(); return@TextButton }
            scope.launch {
                val ok = withContext(Dispatchers.IO) { cancelBill(ctx, ms, reason) }
                confirmCancel = false
                Toast.makeText(ctx, if(ok) "Bill cancelled and stock returned" else "Could not cancel this bill", Toast.LENGTH_LONG).show()
                onChanged(); onClose()
            }
        }) { Text("CANCEL BILL", color = Color.Red, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("KEEP IT") } })

    Dialog(onDismissRequest = { onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.9f).background(Color.White)) {
            Column(Modifier.padding(14.dp).fillMaxSize().verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(detail?.inv ?: "Bill", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text((detail?.date ?: "") + "  \u00b7  " + (detail?.phone ?: ""), fontSize = 12.sp, color = Color.Gray)
                    }
                    TextButton(onClick = { onClose() }) { Text("CLOSE") }
                }
                Text(detail?.buyer ?: "", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Divider()
                Text("ITEMS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046), modifier = Modifier.padding(top = 6.dp))
                detail?.items?.forEach { (desc, amt) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
                        Text(desc, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2)
                        Text("\u20b9" + inr(amt), fontSize = 12.sp)
                    }
                }
                Divider(Modifier.padding(vertical = 6.dp))
                Text("PAYMENT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                val d = detail
                if(d != null) {
                    listOf("Cash" to d.cash, "UPI" to d.upi, "Card" to d.card).forEach { (lab, v) ->
                        if(v > 0.5) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(lab, fontSize = 12.sp, color = Color.Gray); Text("\u20b9" + inr(v), fontSize = 12.sp)
                        }
                    }
                    if(d.finance.isNotBlank()) Text("Finance: " + d.finance, fontSize = 12.sp, color = Color.Gray)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
                        Text("Total", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("\u20b9" + inr(d.total), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    if(d.balance > 0.5) Text("Due \u20b9" + inr(d.balance), fontSize = 13.sp, color = Color.Red, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                Row {
                    Button(onClick = {
                        scope.launch {
                            busy = true
                            val f = withContext(Dispatchers.IO) { renderBill(ctx, ms) }
                            busy = false
                            if(f != null) openPdf(ctx, f) else Toast.makeText(ctx, "This bill has no stored item details, so it cannot be rebuilt", Toast.LENGTH_LONG).show()
                        }
                    }, modifier = Modifier.weight(1f), enabled = !busy) { Text("VIEW", fontSize = 12.sp) }
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(onClick = {
                        scope.launch {
                            busy = true
                            val f = withContext(Dispatchers.IO) { renderBill(ctx, ms) }
                            busy = false
                            if(f != null) sharePdf(ctx, f) else Toast.makeText(ctx, "Nothing to share for this bill", Toast.LENGTH_LONG).show()
                        }
                    }, modifier = Modifier.weight(1f), enabled = !busy) { Text("SHARE", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(10.dp))
                Divider()
                TextButton(onClick = { confirmCancel = true }) { Text("CANCEL THIS BILL", color = Color.Red, fontSize = 12.sp) }
                Text("Stock returns, the number is voided, and the reason is recorded.", fontSize = 10.sp, color = Color.Gray)
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- sales report screen
@Composable
fun SalesReportScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var monthOffset by rememberSaveable { mutableStateOf(latestMonthOffset(ctx)) }
    var tab by rememberSaveable { mutableStateOf("daily") }
    var busy by remember { mutableStateOf(false) }

    val monthStart = remember(monthOffset) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, monthOffset)
        }.timeInMillis
    }
    val monthEnd = remember(monthOffset) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, monthOffset + 1)
        }.timeInMillis
    }
    val monthLabel = remember(monthOffset) { SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).format(Date(monthStart)) }
    var salesLoaded by remember { mutableStateOf(false) }
    val rows by produceState(initialValue = emptyList<SaleRow>(), monthStart) {
        value = withContext(Dispatchers.IO) { loadSalesRows(ctx, monthStart, monthEnd) }
        salesLoaded = true
    }
    // the summary is rebuilt the first time the screen finds it empty, then read in its place
    val dayRows by produceState(initialValue = emptyList<DayBrand>(), monthStart) {
        val from = SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(monthStart))
        val to = SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(monthEnd))
        value = withContext(Dispatchers.IO) {
            if(salesDayIsEmpty(ctx)) rebuildSalesDay(ctx)
            loadSalesDay(ctx, from, to)
        }
    }

    // from the summary table when it has the month, so the header never walks the bills
    val units = if(dayRows.isNotEmpty()) dayRows.sumOf { it.units } else rows.sumOf { it.qty }
    val value = if(dayRows.isNotEmpty()) dayRows.sumOf { it.value } else rows.sumOf { it.amount }
    val bills = rows.map { it.inv }.distinct().size
    val brands = remember(rows) { rows.groupBy { it.brand }.toList().sortedByDescending { it.second.sumOf { r -> r.amount } } }
    val days = remember(dayRows) { dayRows.groupBy { it.day }.toList().sortedByDescending { it.first } }

    LazyColumn(Modifier.padding(14.dp)) {
        item {
        Text("SALES REPORT", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if(!salesLoaded) LoadingRow("Reading the month...")
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { monthOffset -= 1 }) { Text("\u2039", fontSize = 20.sp) }
            Text(monthLabel, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { if(monthOffset < 0) monthOffset += 1 }) { Text("\u203a", fontSize = 20.sp) }
        }
        Row(Modifier.fillMaxWidth()) {
            CrmTile("Units", units.toInt().toString(), Color(0xFF1A1A1A), Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            CrmTile("Value", "\u20b9" + inr(value), Color(0xFF1A1A1A), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            CrmTile("Bills", bills.toString(), Color(0xFF1A1A1A), Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            CrmTile("Average", "\u20b9" + inr(if(units > 0) value / units else 0.0), Color(0xFF2E7D32), Modifier.weight(1f))
        }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState())) {
            listOf("daily" to "Daily", "brands" to "Brands", "log" to "Log").forEach { (id, label) ->
                val on = tab == id
                OutlinedButton(onClick = { tab = id }, modifier = Modifier.padding(end = 6.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                    Text(label, fontSize = 12.sp, color = if(on) Color.White else Color.Black)
                }
            }
        }

        }
        if(rows.isEmpty() && dayRows.isEmpty()) item { Text("No sales in " + monthLabel + ".", fontSize = 13.sp, color = Color.Gray,
            modifier = Modifier.padding(top = 12.dp)) }

        if(tab == "daily") days.forEach { (day, list) ->
            item {
                Row(Modifier.fillMaxWidth().background(Color(0xFFE8EDE8)).padding(vertical = 5.dp, horizontal = 8.dp), Arrangement.SpaceBetween) {
                    Text(day, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                    Text(list.sumOf { it.units }.toInt().toString() + " units  \u00b7  \u20b9" + inr(list.sumOf { it.value }),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                }
            }
            items(list.sortedByDescending { it.value }) { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 8.dp), Arrangement.SpaceBetween) {
                    Text(d.brand, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(d.units.toInt().toString() + "  \u00b7  \u20b9" + inr(d.value), fontSize = 12.sp)
                }
            }
        }

        if(tab == "brands") items(brands) { (b, l) ->
            val v = l.sumOf { it.amount }
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(b, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(l.sumOf { it.qty }.toInt().toString() + " units  \u00b7  \u20b9" + inr(v), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(if(value > 0) ((v * 100.0 / value).toInt()).toString() + "% of the month" else "", fontSize = 10.sp, color = Color.Gray)
                val bands = l.groupBy { bandOf(it.unitPrice) }
                Text(PRICE_BANDS.filter { bands.containsKey(it.first) }
                    .joinToString("  ") { it.first + " " + bands[it.first]!!.sumOf { r -> r.qty }.toInt() },
                    fontSize = 10.sp, color = Color(0xFF1565C0))
            }
            Divider(color = Color(0x14000000))
        }

        if(tab == "log") items(rows.sortedByDescending { it.ms }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.brand + "  " + r.model + (if(r.variant.isBlank()) "" else "  " + r.variant), fontSize = 12.sp, maxLines = 1)
                    Text(r.day + "  \u00b7  " + r.inv, fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                }
                Text("\u20b9" + inr(r.amount), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Divider(color = Color(0x0F000000))
        }

        item {
        Spacer(Modifier.height(10.dp))
        Button(onClick = {
            val intent = createDocIntent("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "Sales_Report_" + SimpleDateFormat("MMM_yyyy", Locale.ENGLISH).format(Date(monthStart)) + ".xlsx")
            launchPicker(ctx, intent, MainActivity.RC_XLSX_REPORT) { uri ->
                if(uri == null) return@launchPicker
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        try {
                            val data = mutableListOf<List<Any>>()
                            data.add(listOf("SALES REPORT - " + monthLabel))
                            data.add(listOf("Units", units.toInt(), "Value", Math.round(value * 100.0) / 100.0, "Bills", bills))
                            data.add(emptyList())
                            data.add(listOf("Date", "Brand", "Units", "Value"))
                            days.sortedBy { it.first }.forEach { (d, l) ->
                                l.forEach { db2 ->
                                    data.add(listOf(d, db2.brand, db2.units.toInt(), Math.round(db2.value * 100.0) / 100.0))
                                }
                            }
                            data.add(emptyList())
                            data.add(listOf("Brand", "Units", "Revenue", "Share %"))
                            brands.forEach { (b, l) ->
                                val v = l.sumOf { it.amount }
                                data.add(listOf(b, l.sumOf { r -> r.qty }.toInt(), Math.round(v * 100.0) / 100.0,
                                    if(value > 0) Math.round(v * 1000.0 / value) / 10.0 else 0.0))
                            }
                            data.add(emptyList())
                            data.add(listOf("Date", "Bill", "Brand", "Model", "Variant", "Price", "Qty", "Total"))
                            rows.sortedByDescending { it.ms }.forEach { r ->
                                data.add(listOf(r.day, r.inv, r.brand, r.model, r.variant,
                                    Math.round(r.unitPrice * 100.0) / 100.0, r.qty, Math.round(r.amount * 100.0) / 100.0))
                            }
                            ctx.contentResolver.openOutputStream(uri)?.use { it.write(xlsxBytes(data, "Sales")) }
                            true
                        } catch(e: Exception) { false }
                    }
                    busy = false
                    Toast.makeText(ctx, if(ok) "Report saved" else "Could not write the file", Toast.LENGTH_LONG).show()
                }
            }
        }, enabled = !busy && rows.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(if(busy) "WRITING..." else "EXPORT XLSX")
        }
        Spacer(Modifier.height(40.dp))
        }
    }
}

// ---------------------------------------------------------------- schemes screen
@Composable
fun SchemeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Scheme?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var schemesLoaded by remember { mutableStateOf(false) }
    var showWarranty by remember { mutableStateOf(false) }
    var wOut by remember { mutableStateOf("") }; var wOutModel by remember { mutableStateOf("") }
    var wIn by remember { mutableStateOf("") }; var wInModel by remember { mutableStateOf("") }
    var wBrand by remember { mutableStateOf("") }; var wCust by remember { mutableStateOf("") }
    var wPhone by remember { mutableStateOf("") }; var wClaim by remember { mutableStateOf("") }
    var wMsg by remember { mutableStateOf("") }
    val warranty by produceState(initialValue = emptyList<WarrantyClaim>(), reload) {
        value = withContext(Dispatchers.IO) { loadWarrantyClaims(ctx) }
    }
    val reversal by produceState(initialValue = 0.0, reload) {
        value = withContext(Dispatchers.IO) { reversalDue(ctx, Long.MIN_VALUE, Long.MAX_VALUE) }
    }
    val promo by produceState(initialValue = 0.0, reload) {
        value = withContext(Dispatchers.IO) { promotionalDue(ctx, Long.MIN_VALUE, Long.MAX_VALUE) }
    }
    val schemes by produceState(initialValue = emptyList<Scheme>(), reload) {
        value = withContext(Dispatchers.IO) { loadSchemes(ctx) }
        schemesLoaded = true
    }
    var dropsLoaded by remember { mutableStateOf(false) }
    val drops by produceState(initialValue = emptyList<PriceDrop>(), reload) {
        value = withContext(Dispatchers.IO) { loadPriceDrops(ctx) }
        dropsLoaded = true
    }
    var showDrop by remember { mutableStateOf(false) }
    var openBillMs by remember { mutableStateOf<Long?>(null) }
    // one read of the year's sales, so every scheme counts against the same rows
    val sales by produceState(initialValue = emptyList<SaleRow>(), reload) {
        val now = System.currentTimeMillis()
        value = withContext(Dispatchers.IO) { loadSalesRows(ctx, now - 400L * 86400000L, now + 86400000L) }
    }

    if(showForm) {
        var name by remember { mutableStateOf(editing?.name ?: "") }
        var brand by remember { mutableStateOf(editing?.brand ?: "") }
        var kind by remember { mutableStateOf(editing?.kind ?: "SLAB") }
        var modelScope by remember { mutableStateOf(editing?.scope ?: "") }
        var fromTxt by remember { mutableStateOf(editing?.let { if(it.fromMs > 0) SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date(it.fromMs)) else "" } ?: "") }
        var toTxt by remember { mutableStateOf(editing?.let { if(it.toMs > 0) SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date(it.toMs)) else "" } ?: "") }
        var perUnitTxt by remember { mutableStateOf(editing?.perUnit?.let { if(it > 0) it.toString() else "" } ?: "") }
        var targetQtyTxt by remember { mutableStateOf(editing?.targetQty?.let { if(it > 0) it.toString() else "" } ?: "") }
        var targetAmtTxt by remember { mutableStateOf(editing?.targetAmt?.let { if(it > 0) it.toString() else "" } ?: "") }
        var slab1 by remember { mutableStateOf(editing?.slabs?.getOrNull(0)?.let { it.fromQty.toInt().toString() + "-" + it.toQty.toInt().toString() + "=" + it.perUnit.toInt() } ?: "") }
        var slab2 by remember { mutableStateOf(editing?.slabs?.getOrNull(1)?.let { it.fromQty.toInt().toString() + "-" + it.toQty.toInt().toString() + "=" + it.perUnit.toInt() } ?: "") }
        var slab3 by remember { mutableStateOf(editing?.slabs?.getOrNull(2)?.let { it.fromQty.toInt().toString() + "-" + it.toQty.toInt().toString() + "=" + it.perUnit.toInt() } ?: "") }
        var planNo by remember { mutableStateOf(editing?.planNo ?: "") }
        var dealerShareTxt by remember { mutableStateOf(editing?.dealerShare?.let { if(it > 0) it.toString() else "" } ?: "") }
        var needsImei by remember { mutableStateOf(editing?.needsImei ?: false) }
        var noCombine by remember { mutableStateOf(editing?.noCombine ?: "") }
        var settleBy by remember { mutableStateOf(editing?.settleBy ?: "Credit note") }
        var settlement by remember { mutableStateOf(editing?.settlement ?: "COMMERCIAL") }
        var modelsTxt by remember { mutableStateOf(editing?.models?.joinToString("\n") { it.modelCode + " = " + it.perUnit.toInt() + (if(it.modelName.isNotBlank() && it.modelName != it.modelCode) " | " + it.modelName else "") } ?: "") }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(if(editing == null) "New scheme" else "Edit scheme") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("Scheme name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                PickerField("Brand", brand, listOf("SAMSUNG","OPPO","VIVO","REALME","REDMI","MOTOROLA","APPLE","TECNO","INFINIX","NOKIA","LAVA","NOTHING","HAPIPOLA","MI","POCO","ONE PLUS","GOOGLE PIXEL"), { brand = it }, Modifier.fillMaxWidth(), allowNew = true)
                Text("Type", fontSize = 12.sp, color = Color.Gray)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    SCHEME_KINDS.forEach { (id, label) ->
                        val on = kind == id
                        OutlinedButton(onClick = { kind = id }, modifier = Modifier.padding(end = 4.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                            Text(label, fontSize = 10.sp, color = if(on) Color.White else Color.Black)
                        }
                    }
                }
                OutlinedTextField(planNo, { planNo = it }, label = { Text("Plan number (e.g. 6.13.2)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(modelScope, { modelScope = it }, label = { Text("Model name filter (blank = all of the brand)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Text("Model codes, as the scheme letter lists them", fontSize = 11.sp, color = Color.Gray)
                OutlinedTextField(modelsTxt, { modelsTxt = it },
                    label = { Text("A576BF = 2885") }, modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp),
                    placeholder = { Text("one per line:\nA576BF = 2885\nA576BG = 4327", fontSize = 12.sp) })
                Text("Paste the letter's list here. Code = rupees per unit, one per line.", fontSize = 10.sp, color = Color.Gray)
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(fromTxt, { fromTxt = it }, label = { Text("From dd-mm-yyyy") }, modifier = Modifier.weight(1f), singleLine = true)
                    Spacer(Modifier.width(5.dp))
                    OutlinedTextField(toTxt, { toTxt = it }, label = { Text("To dd-mm-yyyy") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                when(kind) {
                    "SLAB" -> {
                        Text("Slabs, as from-to=rupees per unit", fontSize = 11.sp, color = Color.Gray)
                        OutlinedTextField(slab1, { slab1 = it }, label = { Text("e.g. 1-3=100") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(slab2, { slab2 = it }, label = { Text("e.g. 4-6=400") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(slab3, { slab3 = it }, label = { Text("e.g. 7-999=700") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Text("The achieved slab rate applies to every unit sold in the period.", fontSize = 10.sp, color = Color.Gray)
                    }
                    "TARGET" -> {
                        Row(Modifier.fillMaxWidth()) {
                            OutlinedTextField(targetQtyTxt, { targetQtyTxt = it.filter { c -> c.isDigit() } }, label = { Text("Units target") }, modifier = Modifier.weight(1f), singleLine = true)
                            Spacer(Modifier.width(5.dp))
                            OutlinedTextField(targetAmtTxt, { targetAmtTxt = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Pays \u20b9") }, modifier = Modifier.weight(1f), singleLine = true)
                        }
                    }
                    else -> OutlinedTextField(perUnitTxt, { perUnitTxt = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("\u20b9 per unit") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(dealerShareTxt, { dealerShareTxt = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Dealer pays \u20b9/unit") }, modifier = Modifier.weight(1f), singleLine = true)
                    Spacer(Modifier.width(5.dp))
                    OutlinedButton(onClick = { settleBy = if(settleBy == "Credit note") "Cash" else "Credit note" }, modifier = Modifier.weight(1f)) {
                        Text(settleBy, fontSize = 11.sp)
                    }
                }
                Text("Dealer share comes out of your margin - the brand does not pay it.", fontSize = 10.sp, color = Color(0xFFB26A00))
                Spacer(Modifier.height(6.dp))
                Text("What the brand sends decides the tax", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                SETTLE_KINDS.forEach { (k, label) ->
                    val on = settlement == k
                    Row(Modifier.fillMaxWidth().clickable { settlement = k }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if(on) "\u25cf" else "\u25cb", fontSize = 13.sp, color = Color(0xFF2E7D32),
                            modifier = Modifier.padding(end = 6.dp))
                        Text(label, fontSize = 11.sp, fontWeight = if(on) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                Text(if(settlement == "GST_NOTE")
                        "The brand has reduced tax on their side, so you must give back the matching input credit in GSTR-3B."
                     else if(settlement == "PROMOTIONAL")
                        "The brand is paying for a service, so you must raise a tax invoice for it - they will claim credit on that."
                     else
                        "No GST adjustment. Your input credit stays exactly as it is.",
                    fontSize = 10.sp, color = Color.Gray)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = needsImei, onCheckedChange = { needsImei = it })
                    Text("Needs the IMEI uploaded in the period", fontSize = 11.sp)
                }
                OutlinedTextField(noCombine, { noCombine = it }, label = { Text("Cannot combine with (e.g. BCB, EMI)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            } },
            confirmButton = { TextButton(onClick = {
                if(name.isBlank()) { Toast.makeText(ctx, "Give the scheme a name", Toast.LENGTH_SHORT).show(); return@TextButton }
                fun parseDate(t: String): Long = try {
                    SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).parse(t.trim())?.time ?: 0L
                } catch(e: Exception) { 0L }
                fun parseSlab(t: String): SchemeSlab? {
                    val m = Regex("""^\s*(\d+)\s*-\s*(\d+)\s*=\s*([\d.]+)\s*$""").find(t) ?: return null
                    return SchemeSlab(m.groupValues[1].toDouble(), m.groupValues[2].toDouble(), m.groupValues[3].toDouble())
                }
                val sl = listOf(slab1, slab2, slab3).mapNotNull { parseSlab(it) }
                val modelList = modelsTxt.split("\n").mapNotNull { line ->
                    val m = Regex("""^\s*([A-Za-z0-9\-]+)\s*[=\t,]\s*([\d.]+)\s*(?:\|\s*(.+))?$""").find(line.trim()) ?: return@mapNotNull null
                    SchemeModel(m.groupValues[1].trim().uppercase(), m.groupValues[3].trim().ifBlank { m.groupValues[1].trim().uppercase() },
                        m.groupValues[2].toDoubleOrNull() ?: 0.0)
                }
                val rec = Scheme(editing?.id ?: 0L, name.trim(), brand.trim(), kind, modelScope.trim(),
                    parseDate(fromTxt), parseDate(toTxt).let { if(it == 0L) Long.MAX_VALUE else it },
                    perUnitTxt.toDoubleOrNull() ?: 0.0, targetQtyTxt.toDoubleOrNull() ?: 0.0,
                    targetAmtTxt.toDoubleOrNull() ?: 0.0, 0.0, 0L, editing?.claimedAmt ?: 0.0,
                    editing?.status ?: "OPEN", editing?.note ?: "", sl,
                    planNo.trim(), dealerShareTxt.toDoubleOrNull() ?: 0.0, needsImei, noCombine.trim(), settleBy,
                    settlement,
                    modelList)
                scope.launch {
                    withContext(Dispatchers.IO) { saveScheme(ctx, rec) }
                    showForm = false; editing = null; reload++
                }
            }) { Text("SAVE") } },
            dismissButton = { TextButton(onClick = { showForm = false; editing = null }) { Text("CANCEL") } })
    }

    if(showWarranty) AlertDialog(
        onDismissRequest = { showWarranty = false },
        title = { Text("Record a warranty replacement") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 460.dp)) {
            Text("The unit leaving stock is not a sale. No GST, no revenue, and the brand owes you one back.",
                fontSize = 11.sp, color = Color.Gray)
            OutlinedTextField(wOut, { wOut = it.filter { ch -> ch.isDigit() }.take(15) }, label={Text("IMEI leaving stock")},
                modifier=Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(wOutModel, { wOutModel = it }, label={Text("Model going out")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(wIn, { wIn = it.filter { ch -> ch.isDigit() }.take(15) }, label={Text("IMEI of the replacement (if any)")},
                modifier=Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(wInModel, { wInModel = it }, label={Text("Model coming back")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(wBrand, { wBrand = it }, label={Text("Brand")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(wClaim, { wClaim = it }, label={Text("Claim / ticket number")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(wCust, { wCust = it }, label={Text("Customer name")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(wPhone, { wPhone = it.filter { ch -> ch.isDigit() }.take(10) }, label={Text("Customer phone")},
                modifier=Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        } },
        confirmButton = { TextButton(onClick = {
            if(wOut.length < 15 || wOutModel.isBlank()) {
                Toast.makeText(ctx, "The IMEI and model leaving stock are needed", Toast.LENGTH_LONG).show()
            } else {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        saveWarrantyClaim(ctx, WarrantyClaim(0, wOut, wOutModel, wIn, wInModel, wBrand,
                            wCust, wPhone, wClaim, System.currentTimeMillis(), false, ""))
                    }
                    wMsg = "Replacement recorded: " + wOutModel + " out of stock, no GST, brand owes you one."
                    wOut = ""; wOutModel = ""; wIn = ""; wInModel = ""; wBrand = ""; wClaim = ""; wCust = ""; wPhone = ""
                    showWarranty = false; reload++
                }
            }
        }) { Text("SAVE") } },
        dismissButton = { TextButton(onClick = { showWarranty = false }) { Text("CANCEL") } })

    if(showDrop) {
        var skuTxt by remember { mutableStateOf("") }
        var modelTxt by remember { mutableStateOf("") }
        var oldTxt by remember { mutableStateOf("") }
        var newTxt by remember { mutableStateOf("") }
        var dateTxt by remember { mutableStateOf(SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date())) }
        val skuList = remember { loadSkuOptions(ctx) }
        val atMs = try { SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).parse(dateTxt.trim())?.time ?: 0L } catch(e: Exception) { 0L }
        val held = remember(skuTxt, atMs) { if(skuTxt.isBlank() || atMs == 0L) 0.0 else unitsHeldOn(ctx, skuTxt.trim(), atMs) }
        val dropAmt = ((oldTxt.toDoubleOrNull() ?: 0.0) - (newTxt.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
        AlertDialog(
            onDismissRequest = { showDrop = false },
            title = { Text("Price protection") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("A price cut on stock you were already holding.", fontSize = 11.sp, color = Color.Gray)
                PickerField("SKU", skuTxt, skuList, { skuTxt = it }, Modifier.fillMaxWidth(), allowNew = false)
                OutlinedTextField(modelTxt, { modelTxt = it }, label = { Text("Model (for the claim)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(oldTxt, { oldTxt = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Old DP \u20b9") },
                        modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(5.dp))
                    OutlinedTextField(newTxt, { newTxt = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("New DP \u20b9") },
                        modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                OutlinedTextField(dateTxt, { dateTxt = it }, label = { Text("Price fell on (dd-mm-yyyy)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(6.dp))
                Text("Held on that day: " + held.toInt() + " unit(s)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("Claim = " + held.toInt() + " \u00d7 \u20b9" + inr(dropAmt) + " = \u20b9" + inr(held * dropAmt),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                if(held <= 0.0) Text("No stock of this SKU was in the shop that day, or none was received through a GRN.",
                    fontSize = 10.sp, color = Color(0xFFB26A00))
            } },
            confirmButton = { TextButton(onClick = {
                if(skuTxt.isBlank() || atMs == 0L) { Toast.makeText(ctx, "Pick a SKU and a date", Toast.LENGTH_SHORT).show(); return@TextButton }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        savePriceDrop(ctx, PriceDrop(0L, skuTxt.trim(), modelTxt.trim(), oldTxt.toDoubleOrNull() ?: 0.0,
                            newTxt.toDoubleOrNull() ?: 0.0, atMs, held, held * dropAmt, ""))
                    }
                    showDrop = false; reload++
                }
            }) { Text("SAVE") } },
            dismissButton = { TextButton(onClick = { showDrop = false }) { Text("CANCEL") } })
    }

    val detail = editing
    if(openBillMs != null) BillSheet(openBillMs!!, onClose = { openBillMs = null }, onChanged = { })
    if(detail != null && !showForm) {
        val p = schemeProgress(sales, detail)
        var claimedTxt by remember(detail.id) { mutableStateOf(if(detail.claimedAmt > 0) detail.claimedAmt.toString() else "") }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(detail.name.ifBlank { "Scheme" }) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text((if(detail.brand.isBlank()) "All brands" else detail.brand) + "  \u00b7  " +
                     SimpleDateFormat("dd-MMM", Locale.ENGLISH).format(Date(detail.fromMs)) + " to " +
                     (if(detail.toMs == Long.MAX_VALUE) "open" else SimpleDateFormat("dd-MMM", Locale.ENGLISH).format(Date(detail.toMs))),
                    fontSize = 11.sp, color = Color.Gray)
                Spacer(Modifier.height(8.dp))
                Text("Sold in scope: " + p.units.toInt() + " unit(s)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(p.slabLabel, fontSize = 12.sp, color = Color(0xFF1565C0))
                if(p.nextLabel.isNotBlank()) Text(p.nextLabel, fontSize = 12.sp, color = Color(0xFFB26A00))
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Earned from the brand", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("\u20b9" + inr(p.earned), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                }
                if(detail.dealerShare > 0.5) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text("You pay (dealer share)", fontSize = 12.sp, color = Color(0xFFB26A00))
                        Text("\u20b9" + inr(detail.dealerShare * p.units), fontSize = 12.sp, color = Color(0xFFB26A00))
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text("Customer benefit", fontSize = 12.sp)
                        Text("\u20b9" + inr(p.earned + detail.dealerShare * p.units), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Settled by " + detail.settleBy.toLowerCase() + (if(detail.needsImei) "  \u00b7  needs IMEI upload" else "") +
                     (if(detail.noCombine.isNotBlank()) "  \u00b7  not with " + detail.noCombine else ""),
                    fontSize = 10.sp, color = Color.Gray)
                if(detail.models.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Model codes", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    detail.models.take(8).forEach { m ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(m.modelCode, fontSize = 11.sp); Text("\u20b9" + inr(m.perUnit) + "/unit", fontSize = 11.sp)
                        }
                    }
                    if(detail.models.size > 8) Text("and " + (detail.models.size - 8) + " more", fontSize = 10.sp, color = Color.Gray)
                }
                if(detail.claimedAmt > 0.5) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Claimed", fontSize = 12.sp, color = Color.Gray)
                    Text("\u20b9" + inr(detail.claimedAmt), fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                // the claim list: one row per unit, with the IMEI that has to be uploaded
                var claims by remember(detail.id) { mutableStateOf(loadClaims(ctx, detail.id)) }
                var building by remember(detail.id) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Claim list", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = {
                        scope.launch {
                            building = true
                            withContext(Dispatchers.IO) { rebuildSchemeClaims(ctx, detail, loadSalesRows(ctx, detail.fromMs, detail.toMs)) }
                            claims = withContext(Dispatchers.IO) { loadClaims(ctx, detail.id) }
                            building = false
                        }
                    }) { Text(if(building) "BUILDING..." else if(claims.isEmpty()) "BUILD LIST" else "REBUILD", fontSize = 11.sp) }
                }
                if(claims.isNotEmpty()) {
                    Text(claims.size.toString() + " unit(s)  \u00b7  \u20b9" + inr(claims.sumOf { it.amount }) +
                         "  \u00b7  " + claims.count { it.status == "ELIGIBLE" } + " awaiting upload",
                        fontSize = 11.sp, color = Color.Gray)
                    claims.take(12).forEach { cl ->
                        Row(Modifier.fillMaxWidth().clickable {
                            val next = when(cl.status) { "ELIGIBLE" -> "UPLOADED"; "UPLOADED" -> "CLAIMED"; "CLAIMED" -> "SETTLED"; else -> "ELIGIBLE" }
                            scope.launch {
                                withContext(Dispatchers.IO) { setClaimStatus(ctx, cl.id, next) }
                                claims = withContext(Dispatchers.IO) { loadClaims(ctx, detail.id) }
                            }
                        }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text((if(cl.imei.isBlank()) "no IMEI" else cl.imei) + "  \u00b7  " + cl.day, fontSize = 11.sp, maxLines = 1)
                                Text(cl.inv + (if(cl.modelCode.isNotBlank()) "  \u00b7  " + cl.modelCode else ""), fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                            }
                            Text("\u20b9" + inr(cl.amount), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { openBillMs = cl.billMs },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 3.dp, vertical = 0.dp)) {
                                Text("BILL \u203a", fontSize = 9.sp)
                            }
                            Text(cl.status, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                color = when(cl.status) { "SETTLED" -> Color(0xFF2E7D32); "CLAIMED" -> Color(0xFF1565C0);
                                    "UPLOADED" -> Color(0xFFB26A00); else -> Color.Red },
                                modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                    if(claims.size > 12) Text("and " + (claims.size - 12) + " more", fontSize = 10.sp, color = Color.Gray)
                    Text("Tap a row to move it along: eligible, uploaded, claimed, settled.", fontSize = 10.sp, color = Color.Gray)
                } else {
                    Text("Build the list to see every unit sold inside this scheme, with the IMEI to upload.",
                        fontSize = 10.sp, color = Color.Gray)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(claimedTxt, { claimedTxt = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Claimed so far \u20b9") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("What the brand has credited, or what you have filed.", fontSize = 10.sp, color = Color.Gray)
            } },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        saveScheme(ctx, detail.copy(claimedAmt = claimedTxt.toDoubleOrNull() ?: 0.0,
                            status = if((claimedTxt.toDoubleOrNull() ?: 0.0) > 0.5) "CLAIMED" else "OPEN"))
                    }
                    editing = null; reload++
                }
            }) { Text("SAVE") } },
            dismissButton = { TextButton(onClick = { showForm = true }) { Text("EDIT") } })
    }

    Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("SCHEMES", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Button(onClick = { editing = null; showForm = true }) { Text("+ ADD", fontSize = 12.sp) }
        }
        Text("What the brands owe you, and how close you are.", fontSize = 12.sp, color = Color.Gray)

        val earned = schemes.sumOf { schemeProgress(sales, it).earned }
        val unclaimed = schemes.filter { it.claimedAmt <= 0.5 }.sumOf { schemeProgress(sales, it).earned }
        val awaiting = remember(schemes, reload) {
            var n = 0
            for(sc in schemes) { n += try { loadClaims(ctx, sc.id).count { it.status == "ELIGIBLE" } } catch(e: Exception) { 0 } }
            n
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            CrmTile("Earned", "\u20b9" + inr(earned), Color(0xFF2E7D32), Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            CrmTile("Not yet claimed", "\u20b9" + inr(unclaimed), if(unclaimed > 0.5) Color(0xFFB26A00) else Color.Gray, Modifier.weight(1f))
        }

        if(awaiting > 0) {
            Card(Modifier.fillMaxWidth().padding(top = 8.dp)) { Row(Modifier.padding(10.dp)) {
                Text("\u26a0 " + awaiting + " unit(s) eligible and not yet uploaded to the brand portal. " +
                     "An IMEI uploaded after the scheme period earns nothing.",
                    fontSize = 11.sp, color = Color(0xFFB26A00), fontWeight = FontWeight.Bold)
            }}
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("PRICE PROTECTION", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046), modifier = Modifier.weight(1f))
            TextButton(onClick = { showDrop = true }) { Text("+ ADD", fontSize = 11.sp) }
        }
        if(drops.isEmpty()) Text("A price cut on stock you were holding. Add one and the app counts the units.",
            fontSize = 11.sp, color = Color.Gray)
        drops.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.sku + (if(d.model.isNotBlank()) "  \u00b7  " + d.model else ""), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(d.effectiveMs)) + "  \u00b7  " +
                         d.heldUnits.toInt() + " held  \u00b7  \u20b9" + inr(d.oldDp - d.newDp) + " drop", fontSize = 10.sp, color = Color.Gray)
                }
                Text("\u20b9" + inr(d.claimAmt), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
            }
            Divider(color = Color(0x14000000))
        }
        if(!schemesLoaded) LoadingRow("Reading the schemes...")
        Card(Modifier.fillMaxWidth().padding(top = 6.dp)) { Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("WARRANTY REPLACEMENTS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                TextButton(onClick = { showWarranty = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("RECORD ONE", fontSize = 11.sp, color = Color(0xFF2E7D32))
                }
            }
            Text("A free replacement carries no GST and no credit reversal. It is neither a sale nor a deletion - it is this document.",
                fontSize = 10.sp, color = Color.Gray)
            if(wMsg.isNotBlank()) Text(wMsg, fontSize = 10.sp, color = Color(0xFF2E7D32), modifier = Modifier.padding(top = 3.dp))
            val owing = warranty.count { !it.replenished }
            if(owing > 0) {
                Text("\u26a0 " + owing + " replacement(s) the brands still owe you", fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, color = Color(0xFFB26A00), modifier = Modifier.padding(top = 4.dp))
                warranty.filter { !it.replenished }.take(6).forEach { wc ->
                    Text((wc.brand.ifBlank { "brand" }) + "  \u00b7  " + wc.outModel + "  \u00b7  " +
                         (if(wc.claimNo.isBlank()) "no claim no." else wc.claimNo),
                        fontSize = 10.sp, color = Color(0xFF465046))
                }
            }
        } }
        if(reversal > 0.5 || promo > 0.5) Card(Modifier.fillMaxWidth().padding(top = 6.dp)) { Column(Modifier.padding(10.dp)) {
            Text("WHAT THE BRANDS HAVE SENT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
            if(reversal > 0.5) {
                Text("\u26a0 GST tax credit notes on \u20b9" + inr(reversal), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB26A00))
                Text("The brand has reduced tax on their side. Accept these in IMS and reverse the matching input credit in GSTR-3B.",
                    fontSize = 10.sp, color = Color.Gray)
            }
            if(promo > 0.5) {
                Text("Promotional service payments \u20b9" + inr(promo), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0),
                    modifier = Modifier.padding(top = 4.dp))
                Text("These are payment for a service. Raise a tax invoice for them - the brand will claim credit on that.",
                    fontSize = 10.sp, color = Color.Gray)
            }
            Text("A commercial credit note needs nothing: your input credit stays intact.", fontSize = 10.sp, color = Color.Gray,
                modifier = Modifier.padding(top = 4.dp))
        } }
        if(schemes.isEmpty() && schemesLoaded) {
            Text("No schemes yet.", fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 12.dp))
            Text("Add one when a brand announces an offer: the plan number, the period, the model codes and the payout per unit. " +
                 "The app then counts your sales against it and tells you which IMEIs still need uploading.",
                fontSize = 11.sp, color = Color.Gray)
            Text("Add the slab or target scheme the brand gave you, and the app counts your sales against it.",
                fontSize = 12.sp, color = Color.Gray)
        }
        schemes.forEach { sc ->
            val p = schemeProgress(sales, sc)
            Column(Modifier.fillMaxWidth().clickable { editing = sc }.padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(sc.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("\u20b9" + inr(p.earned), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                }
                Text((if(sc.planNo.isNotBlank()) sc.planNo + "  \u00b7  " else "") + (if(sc.brand.isBlank()) "All brands" else sc.brand) +
                     "  \u00b7  " + p.units.toInt() + " unit(s)  \u00b7  " + p.slabLabel,
                    fontSize = 11.sp, color = Color.Gray, maxLines = 2)
                if(p.nextLabel.isNotBlank()) Text(p.nextLabel, fontSize = 11.sp, color = Color(0xFFB26A00))
            }
            Divider(color = Color(0x14000000))
        }
        Spacer(Modifier.height(40.dp))
    }
}

// ---------------------------------------------------------------- margin screen
@Composable
fun MarginScreen() {
    val ctx = LocalContext.current
    var monthOffset by rememberSaveable { mutableStateOf(latestMonthOffset(ctx)) }
    var openBrand by remember { mutableStateOf("") }
    var openBill by remember { mutableStateOf<Long?>(null) }
    val monthStart = remember(monthOffset) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, monthOffset)
        }.timeInMillis
    }
    val monthEnd = remember(monthOffset) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, monthOffset + 1)
        }.timeInMillis
    }
    val monthLabel = remember(monthOffset) { SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).format(Date(monthStart)) }
    val straddle by produceState(initialValue = emptyList<StraddleRow>(), monthStart) {
        value = withContext(Dispatchers.IO) { loadStraddle(ctx, monthStart, monthEnd) }
    }
    var marginLoaded by remember { mutableStateOf(false) }
    var marginTry by remember { mutableStateOf(0) }
    val report by produceState(initialValue = MarginReport(), monthStart, marginTry) {
        value = withContext(Dispatchers.IO) {
            loadWithRetry("margin", MarginReport()) { loadMargin(ctx, monthStart, monthEnd) }
        }
        marginLoaded = true
    }

    if(openBill != null) BillSheet(openBill!!, onClose = { openBill = null }, onChanged = { })

    Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
        Text("MARGIN", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if(!marginLoaded) LoadingRow("Reading the month...")
        if(marginLoaded && loaderErrors["margin"] != null)
            TextButton(onClick = { marginTry++ }, contentPadding = PaddingValues(0.dp)) { Text("TRY AGAIN", fontSize = 11.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { monthOffset -= 1 }) { Text("\u2039", fontSize = 20.sp) }
            Text(monthLabel, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { if(monthOffset < 0) monthOffset += 1 }) { Text("\u203a", fontSize = 20.sp) }
        }

        Row(Modifier.fillMaxWidth()) {
            CrmTile("Sales", "\u20b9" + inr(report.sales), Color(0xFF1A1A1A), Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            CrmTile("Gross margin", "\u20b9" + inr(report.gross), Color(0xFF1565C0), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            CrmTile("Scheme earned", "\u20b9" + inr(report.scheme), Color(0xFF2E7D32), Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            CrmTile("True margin", "\u20b9" + inr(report.net),
                if(report.net < 0) Color.Red else Color(0xFF2E7D32), Modifier.weight(1f))
        }

        // the honest line: what the brand owes, minus what the shop gave away
        Card(Modifier.fillMaxWidth().padding(top = 8.dp)) { Column(Modifier.padding(12.dp)) {
            val row: @Composable (String, Double, Boolean, Color) -> Unit = { k, v, bold, col ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(k, fontSize = if(bold) 11.sp else 10.sp, fontWeight = if(bold) FontWeight.Bold else FontWeight.Normal,
                        color = if(bold) Color(0xFF1A1A1A) else Color.Gray)
                    Text((if(v < 0) "\u2212\u20b9" else "\u20b9") + inr(Math.abs(v)),
                        fontSize = if(bold) 12.sp else 10.sp, fontWeight = if(bold) FontWeight.Bold else FontWeight.Normal, color = col)
                }
            }
            row("Sales", report.sales, false, Color(0xFF1A1A1A))
            row("Cost of goods", -report.cogs, false, Color(0xFF1A1A1A))
            row("Gross margin", report.gross, true, Color(0xFF1565C0))
            if(report.scheme > 0.5) row("Scheme earned from brands", report.scheme, false, Color(0xFF1A1A1A))
            if(report.dealerShare > 0.5) row("Dealer share you paid", -report.dealerShare, false, Color(0xFFB26A00))
            if(report.subsidy > 0.5) row("Interest subsidy you bore", -report.subsidy, false, Color(0xFFB26A00))
            Divider(Modifier.padding(vertical = 4.dp))
            row("True margin", report.net, true, if(report.net < 0) Color.Red else Color(0xFF2E7D32))
            if(report.sales > 0) Text("That is " + String.format("%.1f", report.net * 100.0 / report.sales) + "% of sales.",
                fontSize = 11.sp, color = Color.Gray)
        }}

        if(straddle.isNotEmpty()) Card(Modifier.fillMaxWidth().padding(top = 8.dp)) { Column(Modifier.padding(10.dp)) {
            Text("\u26a0 STRADDLE - SOLD ACROSS A RATE CHANGE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB26A00))
            Text("Stock received at one rate and sold at another leaves a real input-credit gap. It posts nothing; it is a number to know.",
                fontSize = 10.sp, color = Color.Gray)
            Spacer(Modifier.height(6.dp))
            straddle.take(12).forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.model.ifBlank { "\u2014" }, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(r.units.toString() + " unit(s)  \u00b7  received at " + inr(r.receivedRate) + "%  \u00b7  sold at " + inr(r.soldRate) + "%",
                            fontSize = 9.sp, color = Color.Gray)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text((if(r.gap < 0) "\u2212\u20b9" else "\u20b9") + inr(Math.abs(r.gap)), fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, color = if(r.gap < 0) Color.Red else Color(0xFF2E7D32))
                        Text("credit " + (if(r.gap < 0) "short" else "extra"), fontSize = 9.sp, color = Color.Gray)
                    }
                }
            }
            if(straddle.size > 12) Text("and " + (straddle.size - 12) + " more this month", fontSize = 10.sp, color = Color.Gray)
            Divider(Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("Total gap", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text((if(straddle.sumOf { it.gap } < 0) "\u2212\u20b9" else "\u20b9") + inr(Math.abs(straddle.sumOf { it.gap })),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB26A00))
            }
        } }

        if(report.noCost > 0) Card(Modifier.fillMaxWidth().padding(top = 8.dp)) { Row(Modifier.padding(10.dp)) {
            Text("\u26a0 " + report.noCost + " of " + report.bills + " bills carry no cost, so their margin shows as 100%. " +
                 "Imported history has no purchase price - set it on the stock, or read this report only for bills made here.",
                fontSize = 11.sp, color = Color(0xFFB26A00))
        }}
        if(report.awaiting > 0.5) Text("\\u20b9" + inr(report.awaiting) + " still awaited from lenders - not counted as margin yet.",
            fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))

        Text("BY BRAND", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046), modifier = Modifier.padding(top = 12.dp))
        // a brand opens its bills, so the number can be checked against the paper
        report.lines.forEach { l ->
            val open = openBrand == l.brand
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().clickable { openBrand = if(open) "" else l.brand },
                    Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text((if(open) "\u25be " else "\u25b8 ") + l.brand, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("\u20b9" + inr(l.sales), fontSize = 13.sp)
                }
                Text("cost \u20b9" + inr(l.cogs) + (if(l.scheme > 0.5) "  \u00b7  scheme +\u20b9" + inr(l.scheme) else "") +
                     (if(l.dealerShare > 0.5) "  \u00b7  dealer \u2212\u20b9" + inr(l.dealerShare) else "") +
                     (if(l.subsidy > 0.5) "  \u00b7  subsidy \u2212\u20b9" + inr(l.subsidy) else ""),
                    fontSize = 10.sp, color = Color.Gray)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("margin \u20b9" + inr(l.net) + (if(l.sales > 0) "  (" + String.format("%.1f", l.net * 100.0 / l.sales) + "%)" else ""),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if(l.net < 0) Color.Red else Color(0xFF2E7D32))
                    Text("gross \u20b9" + inr(l.gross), fontSize = 11.sp, color = Color.Gray)
                }
                if(open) {
                    Spacer(Modifier.height(4.dp))
                    l.bills.take(30).forEach { b ->
                        Row(Modifier.fillMaxWidth().clickable { openBill = b.ms }.padding(vertical = 2.dp),
                            Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(b.inv, fontSize = 11.sp, maxLines = 1)
                                Text(b.day + "  \u00b7  \u20b9" + inr(b.sales), fontSize = 10.sp, color = Color.Gray)
                            }
                            Text("margin \u20b9" + inr(b.margin), fontSize = 10.sp,
                                color = if(b.margin < 0) Color.Red else Color(0xFF2E7D32))
                            Text("  \u203a", fontSize = 12.sp, color = Color.Gray)
                        }
                    }
                    if(l.bills.size > 30) Text("and " + (l.bills.size - 30) + " more in this month", fontSize = 10.sp, color = Color.Gray)
                }
            }
            Divider(color = Color(0x14000000))
        }
        LoadErrorNote("margin")
        if(report.lines.isEmpty()) Text(
            if(report.bills > 0) report.bills.toString() + " bill(s) in " + monthLabel + " but no line details on them - they were saved by an older version, or the file carried none."
            else "No bills in " + monthLabel + ". Step back a month, or make a bill and this fills itself.", fontSize = 13.sp, color = Color.Gray,
            modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(40.dp))
    }
}

// ---------------------------------------------------------------- gst returns screen
@Composable
fun GstScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var monthOffset by rememberSaveable { mutableStateOf(latestMonthOffset(ctx)) }
    val monthStart = remember(monthOffset) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, monthOffset)
        }.timeInMillis
    }
    val monthEnd = remember(monthOffset) {
        Calendar.getInstance().apply {
            timeInMillis = monthStart; add(Calendar.MONTH, 1)
        }.timeInMillis
    }
    val monthLabel = remember(monthOffset) { SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).format(Date(monthStart)) }
    var gstLoaded by remember { mutableStateOf(false) }
    val g by produceState(initialValue = Gstr1(), monthStart) {
        value = withContext(Dispatchers.IO) { loadGstr1(ctx, monthStart, monthEnd) }
        gstLoaded = true
    }
    var gstReload by remember { mutableStateOf(0) }
    val creditNotes by produceState(initialValue = emptyList<CreditNote>(), monthStart, gstReload) {
        value = withContext(Dispatchers.IO) { loadCreditNotes(ctx, monthStart, monthEnd) }
    }
    val docSeries by produceState(initialValue = emptyList<DocSeries>(), monthStart) {
        value = withContext(Dispatchers.IO) { loadDocSeries(ctx, monthStart, monthEnd) }
    }
    var rateHsn by remember { mutableStateOf("") }
    var ratePct by remember { mutableStateOf("") }
    var rateFrom by remember { mutableStateOf(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date())) }
    var rateMsg by remember { mutableStateOf("") }
    var rateReload by remember { mutableStateOf(0) }
    val hsnRates by produceState(initialValue = emptyList<Triple<String, Double, Long>>(), rateReload) {
        value = withContext(Dispatchers.IO) { loadHsnRates(ctx) }
    }

    LazyColumn(Modifier.padding(14.dp)) {
        item {
            Text("GST RETURNS", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if(!gstLoaded) LoadingRow("Building the return...")
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { monthOffset -= 1 }) { Text("\u2039", fontSize = 20.sp) }
                Text(monthLabel, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { if(monthOffset < 0) monthOffset += 1 }) { Text("\u203a", fontSize = 20.sp) }
            }
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text("GSTR-1 SUMMARY", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                val row: @Composable (String, String, Boolean, Color) -> Unit = { k, v, bold, col ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(k, fontSize = if(bold) 11.sp else 10.sp, fontWeight = if(bold) FontWeight.Bold else FontWeight.Normal)
                        Text(v, fontSize = if(bold) 12.sp else 10.sp, fontWeight = if(bold) FontWeight.Bold else FontWeight.Normal, color = col)
                    }
                }
                row("B2B invoices", g.b2b.size.toString() + "  \u00b7  \u20b9" + inr(g.b2b.sumOf { it.taxable }), false, Color(0xFF1A1A1A))
                row("B2C large (inter-state, over 2.5L)", g.b2cLarge.size.toString() + "  \u00b7  \u20b9" + inr(g.b2cLarge.sumOf { it.taxable }), false, Color(0xFF1A1A1A))
                row("B2C small (summarised)", g.b2cSmall.size.toString() + "  \u00b7  \u20b9" + inr(g.b2cSmall.sumOf { it.taxable }), false, Color(0xFF1A1A1A))
                Divider(Modifier.padding(vertical = 4.dp))
                row("Taxable value", "\u20b9" + fmt(g.taxable), false, Color(0xFF1A1A1A))
                row("CGST", "\u20b9" + fmt(g.cgst), false, Color(0xFF1A1A1A))
                row("SGST", "\u20b9" + fmt(g.sgst), false, Color(0xFF1A1A1A))
                row("IGST", "\u20b9" + fmt(g.igst), false, Color(0xFF1A1A1A))
                row("Total", "\u20b9" + fmt(g.total), true, Color(0xFF1A1A1A))
            }}
            if(g.count == 0) {
                Text("No bills in " + monthLabel + ".", fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 10.dp))
                Text("Step back a month, or make a bill and this fills itself.", fontSize = 11.sp, color = Color.Gray)
            }
            // filing a return freezes the month: after this a bill can only be corrected, not removed
            OutlinedButton(onClick = {
                scope.launch {
                    val n = withContext(Dispatchers.IO) { markMonthFiled(ctx, monthStart, monthEnd) }
                    Toast.makeText(ctx, if(n > 0) n.toString() + " bill(s) frozen - this month is filed. A correction now needs a credit note."
                                            else "Every bill in this month is already frozen.", Toast.LENGTH_LONG).show()
                    gstReload++
                }
            }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("MARK THIS MONTH FILED", fontSize = 11.sp)
            }
            Text("Once a month is filed its bills cannot be cancelled or edited. That is the point - the return and the book must agree.",
                fontSize = 9.sp, color = Color.Gray)
            if(creditNotes.isNotEmpty()) {
                val cnTax = creditNotes.sumOf { it.tax }
                Text("\u26a0 " + creditNotes.size + " credit note(s) this month, reversing \u20b9" + inr(cnTax) + " of tax.",
                    fontSize = 11.sp, color = Color(0xFFB26A00), modifier = Modifier.padding(top = 6.dp))
                Text("These belong in GSTR-1 as a separate series, not as a cancelled bill.", fontSize = 10.sp, color = Color.Gray)
                creditNotes.take(6).forEach { cn ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
                        Text(cn.cnNo + "  \u2190  " + cn.billInv, fontSize = 10.sp)
                        Text("\u2212\u20b9" + inr(cn.tax), fontSize = 10.sp, color = Color(0xFFB26A00))
                    }
                }
            }
            if(g.cancelled > 0) {
                Text("\u26a0 " + g.cancelled + " cancelled bill(s) are left out of this return.",
                    fontSize = 11.sp, color = Color(0xFFB26A00), modifier = Modifier.padding(top = 6.dp))
                Text("A bill already filed needs a credit note, not a cancellation. That is not built yet - tell your CA.",
                    fontSize = 10.sp, color = Color.Gray)
            }
        }

        // Table 13: the documents issued. It can only be honest because a cancelled number is
        // kept and never handed out again.
        if(docSeries.isNotEmpty()) {
            item {
                Spacer(Modifier.height(12.dp))
                Text("TABLE 13 - DOCUMENTS ISSUED", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                Text("Every number issued this month, series by series, with the cancelled ones counted.", fontSize = 10.sp, color = Color.Gray)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text("SERIES", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1.4f))
                    Text("FROM", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1.2f))
                    Text("TO", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1.2f))
                    Text("ISSUED", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(0.7f))
                    Text("CANC", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(0.7f))
                }
                Divider()
            }
            items(docSeries) { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(d.series, fontSize = 10.sp, modifier = Modifier.weight(1.4f), maxLines = 1)
                    Text(d.first.substringAfterLast('/'), fontSize = 10.sp, modifier = Modifier.weight(1.2f))
                    Text(d.last.substringAfterLast('/'), fontSize = 10.sp, modifier = Modifier.weight(1.2f))
                    Text(d.total.toString(), fontSize = 10.sp, modifier = Modifier.weight(0.7f))
                    Text(if(d.cancelled == 0) "\u2013" else d.cancelled.toString(), fontSize = 10.sp,
                        color = if(d.cancelled == 0) Color.Gray else Color(0xFFB26A00), modifier = Modifier.weight(0.7f))
                }
                Divider(color = Color(0x14000000))
            }
        }

        if(g.b2b.isNotEmpty()) item {
            Spacer(Modifier.height(10.dp))
            Text("B2B - WITH THE BUYER'S GSTIN", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
            Text("GSTIN \u00b7 invoice \u00b7 date \u00b7 place of supply \u00b7 taxable \u00b7 tax", fontSize = 10.sp, color = Color.Gray)
        }
        items(g.b2b.take(80)) { b ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(b.gstin, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(b.inv + "  \u00b7  " + b.day + "  \u00b7  POS " + b.state.ifBlank { "-" }, fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("\u20b9" + inr(b.taxable), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("tax " + inr(b.cgst + b.sgst + b.igst), fontSize = 10.sp, color = Color.Gray)
                }
            }
            Divider(color = Color(0x10000000))
        }

        if(g.hsn.isNotEmpty()) item {
            Spacer(Modifier.height(10.dp))
            Text("HSN SUMMARY (TABLE 12)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
            Text("HSN \u00b7 quantity \u00b7 taxable \u00b7 tax", fontSize = 10.sp, color = Color.Gray)
        }
        items(g.hsn.take(40)) { (code, taxable, tax) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
                Text(code, fontSize = 11.sp)
                Text(inr(taxable) + "  \u00b7  tax " + inr(tax), fontSize = 11.sp, color = Color.Gray)
            }
        }

        item {
            Spacer(Modifier.height(14.dp))
            Text("GST RATE CHANGE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
            Text("A rate is a property of time. Change it here once and every bill from that date uses it - " +
                 "no product edits, no history lost.", fontSize = 10.sp, color = Color.Gray)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                OutlinedTextField(rateHsn, { rateHsn = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(8) },
                    label={Text("HSN")}, modifier=Modifier.weight(0.5f), singleLine = true)
                Spacer(Modifier.width(5.dp))
                OutlinedTextField(ratePct, { ratePct = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label={Text("Rate %")}, modifier=Modifier.weight(0.4f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            OutlinedTextField(rateFrom, { rateFrom = it }, label={Text("Applies from (dd-MMM-yyyy)")},
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    val h = rateHsn.trim(); val r = ratePct.toDoubleOrNull()
                    if(h.isBlank() || r == null) { rateMsg = "Enter an HSN code and a rate." }
                    else {
                        val eff = try {
                            SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).parse(rateFrom.trim())?.time ?: System.currentTimeMillis()
                        } catch(e: Exception) { System.currentTimeMillis() }
                        val ok = setHsnRate(ctx, h, r, eff)
                        rateMsg = if(ok) "HSN " + h + " is now " + r + "% from " +
                            SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(eff)) + "."
                                  else "That rate could not be saved."
                        rateReload++
                    }
                }) { Text("SET THE RATE", fontSize = 12.sp) }
                Spacer(Modifier.width(8.dp))
                Text(rateMsg, fontSize = 10.sp, color = if(rateMsg.startsWith("HSN")) Color(0xFF2E7D32) else Color.Red,
                    modifier = Modifier.weight(1f))
            }
            if(hsnRates.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("In force today", fontSize = 10.sp, color = Color.Gray)
                hsnRates.take(12).forEach { (code, rate, _) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), Arrangement.SpaceBetween) {
                        Text(code, fontSize = 10.sp)
                        Text(rate.toString() + "%", fontSize = 10.sp, color = Color(0xFF465046))
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                val intent = createDocIntent("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "GSTR1_" + SimpleDateFormat("MMM_yyyy", Locale.ENGLISH).format(Date(monthStart)) + ".xlsx")
                launchPicker(ctx, intent, MainActivity.RC_GSTR1) { uri ->
                    if(uri == null) return@launchPicker
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            try {
                                val data = mutableListOf<List<Any>>()
                                data.add(listOf("GSTR-1", monthLabel))
                                data.add(emptyList())
                                data.add(listOf("Section", "Count", "Taxable", "CGST", "SGST", "IGST"))
                                fun sec(name: String, l: List<Gstr1Bill>) = data.add(listOf(name, l.size,
                                    Math.round(l.sumOf { it.taxable } * 100.0) / 100.0,
                                    Math.round(l.sumOf { it.cgst } * 100.0) / 100.0,
                                    Math.round(l.sumOf { it.sgst } * 100.0) / 100.0,
                                    Math.round(l.sumOf { it.igst } * 100.0) / 100.0))
                                sec("B2B", g.b2b); sec("B2C large", g.b2cLarge); sec("B2C small", g.b2cSmall)
                                data.add(listOf("TOTAL", g.count, Math.round(g.taxable * 100.0) / 100.0,
                                    Math.round(g.cgst * 100.0) / 100.0, Math.round(g.sgst * 100.0) / 100.0,
                                    Math.round(g.igst * 100.0) / 100.0))
                                data.add(emptyList())
                                data.add(listOf("B2B detail"))
                                data.add(listOf("GSTIN", "Invoice", "Date", "Place of supply", "Taxable", "CGST", "SGST", "IGST", "Total"))
                                g.b2b.forEach { b -> data.add(listOf(b.gstin, b.inv, b.day, b.state,
                                    Math.round(b.taxable * 100.0) / 100.0, Math.round(b.cgst * 100.0) / 100.0,
                                    Math.round(b.sgst * 100.0) / 100.0, Math.round(b.igst * 100.0) / 100.0,
                                    Math.round(b.total * 100.0) / 100.0)) }
                                data.add(emptyList())
                                data.add(listOf("HSN summary"))
                                data.add(listOf("HSN", "Taxable", "Tax"))
                                g.hsn.forEach { (code, tx, tax) -> data.add(listOf(code,
                                    Math.round(tx * 100.0) / 100.0, Math.round(tax * 100.0) / 100.0)) }
                                ctx.contentResolver.openOutputStream(uri)?.use { it.write(xlsxBytes(data, "GSTR-1")) }
                                true
                            } catch(e: Exception) { false }
                        }
                        Toast.makeText(ctx, if(ok) "GSTR-1 exported" else "Could not write the file", Toast.LENGTH_LONG).show()
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("EXPORT GSTR-1") }
            Text("Give this to your CA. It is the working, not the portal upload file.",
                fontSize = 10.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(40.dp))
        }
    }
}

// ---------------------------------------------------------------- price list screen
@Composable
fun PriceListScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<PricePlan?>(null) }
    var busy by remember { mutableStateOf(false) }
    var brand by rememberSaveable { mutableStateOf("") }
    var createMissing by rememberSaveable { mutableStateOf(true) }
    // a price list carries a date; the row it replaces must end the day before that date
    var effDate by rememberSaveable { mutableStateOf(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date())) }
    var done by remember { mutableStateOf("") }
    val brands = remember { loadBrands(ctx) }
    val priced = remember(done) { loadSkuPrices(ctx) }

    LazyColumn(Modifier.padding(14.dp)) {
        item {
            Text("PRICE LIST", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Import the sheet a brand sends. It sets DP, MOP and the landing price for cash, card and finance on each model code.",
                fontSize = 11.sp, color = Color.Gray)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }
                launchPicker(ctx, intent, MainActivity.RC_PRICE_LIST) { uri ->
                    if(uri == null) return@launchPicker
                    busy = true
                    scope.launch {
                        val rows = withContext(Dispatchers.IO) { readXlsxRows(ctx, uri) }
                        plan = withContext(Dispatchers.Default) { parsePriceList(rows) }
                        busy = false
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if(busy) "READING..." else "CHOOSE A PRICE LIST") }
            Spacer(Modifier.height(6.dp))
            Text(priced.size.toString() + " product(s) already carry a price.", fontSize = 11.sp, color = Color.Gray)
            if(done.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(done, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
            }
        }

        val p = plan
        if(p != null) {
            item {
                Spacer(Modifier.height(10.dp))
                if(p.error.isNotBlank()) {
                    Text(p.error, fontSize = 12.sp, color = Color.Red)
                } else {
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(10.dp)) {
                        Text("FOUND IN THE SHEET", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Priced rows", fontSize = 12.sp); Text(p.rows.size.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        if(p.noCode > 0) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("Rows without a model code", fontSize = 12.sp); Text(p.noCode.toString(), fontSize = 12.sp, color = Color(0xFFB26A00))
                        }
                        Text("These match a product by its model code. Products without a code are matched by name, and anything unmatched can be created.",
                            fontSize = 10.sp, color = Color.Gray)
                    }}
                    Spacer(Modifier.height(8.dp))
                    Text("First five rows", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                    p.rows.take(5).forEach { r ->
                        Text(r.modelCode + (if(r.modelName.isBlank()) "" else "  \u00b7  " + r.modelName) +
                             "   DP " + inr(r.dp) + "  MOP " + inr(r.mop) +
                             (if(r.card > 0) "  card " + inr(r.card) else ""),
                            fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                    }
                    Spacer(Modifier.height(8.dp))
                    PickerField("Brand for new products", brand, brands, { brand = it }, Modifier.fillMaxWidth(), allowNew = true)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = createMissing, onCheckedChange = { createMissing = it })
                        Text("Create a product for codes I do not have yet", fontSize = 11.sp)
                    }
                    OutlinedTextField(effDate, { effDate = it }, label={Text("Prices apply from (dd-MMM-yyyy)")},
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        supportingText = { Text("The row in force closes the day before this date.", fontSize = 9.sp) })
                    Button(onClick = {
                        busy = true
                        scope.launch {
                            val eff = try {
                                SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).parse(effDate.trim())?.time ?: System.currentTimeMillis()
                            } catch(e: Exception) { System.currentTimeMillis() }
                            val out = withContext(Dispatchers.IO) { applyPriceList(ctx, p, brand.trim().uppercase(), createMissing, eff) }
                            busy = false
                            plan = null
                            done = "Imported: " + out.matched + " updated, " + out.created + " created" +
                                (if(out.skipped > 0) ", " + out.skipped + " skipped" else "")
                        }
                    }, enabled = !busy && (createMissing || brand.isNotBlank()), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(if(busy) "IMPORTING..." else "IMPORT " + p.rows.size + " ROWS")
                    }
                }
            }
        }

        if(priced.isNotEmpty()) item {
            Spacer(Modifier.height(12.dp))
            Text("PRICES IN THE APP", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
            Text("SKU \u00b7 DP \u00b7 MOP \u00b7 cash \u00b7 card \u00b7 finance", fontSize = 10.sp, color = Color.Gray)
        }
        items(priced.take(60)) { (sku, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
                Text(sku, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(inr(v[0]) + " \u00b7 " + inr(v[1]) + (if(v[3] > 0) " \u00b7 " + inr(v[3]) else ""),
                    fontSize = 10.sp, color = Color.Gray)
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// ---------------------------------------------------------------- supplier payments screen
@Composable
fun SupplierPayScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    var paying by remember { mutableStateOf<SupplierDue?>(null) }
    var duesLoaded by remember { mutableStateOf(false) }
    val dues by produceState(initialValue = emptyList<SupplierDue>(), reload) {
        value = withContext(Dispatchers.IO) { loadSupplierDues(ctx) }
        duesLoaded = true
    }
    val totalDue = dues.sumOf { it.outstanding }

    if(paying != null) {
        val d = paying!!
        var amount by remember(d.distributor) { mutableStateOf(if(d.outstanding > 0) d.outstanding.toString() else "") }
        var mode by remember(d.distributor) { mutableStateOf("NEFT") }
        var ref by remember(d.distributor) { mutableStateOf("") }
        var onAccount by remember(d.distributor) { mutableStateOf(false) }
        val grns = remember(d.distributor) { loadGrnsFor(ctx, d.distributor) }
        var grnId by remember(d.distributor) { mutableStateOf(grns.firstOrNull()?.first ?: 0L) }
        AlertDialog(
            onDismissRequest = { paying = null },
            title = { Text(d.distributor) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Outstanding \u20b9" + inr(d.outstanding) + (if(d.unapplied > 0.5) "  \u00b7  \u20b9" + inr(d.unapplied) + " unapplied" else ""),
                    fontSize = 12.sp, color = Color.Gray)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { onAccount = false }, modifier = Modifier.weight(1f).padding(end = 4.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(!onAccount) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text("ONE CHALLAN", fontSize = 11.sp, color = if(!onAccount) Color.White else Color.Black)
                    }
                    OutlinedButton(onClick = { onAccount = true }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(onAccount) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text("LUMP SUM", fontSize = 11.sp, color = if(onAccount) Color.White else Color.Black)
                    }
                }
                if(!onAccount) {
                    Text("Which challan", fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))
                    grns.take(12).forEach { (id, label) ->
                        val on = grnId == id
                        OutlinedButton(onClick = { grnId = id }, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF1565C0) else Color.Transparent)) {
                            Text(label, fontSize = 11.sp, color = if(on) Color.White else Color.Black, maxLines = 1)
                        }
                    }
                } else {
                    Text("A lump sum sits on the distributor's account until you apply it to a challan.",
                        fontSize = 10.sp, color = Color(0xFFB26A00), modifier = Modifier.padding(top = 4.dp))
                }
                OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Amount \u20b9") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Row(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { mode = if(mode == "NEFT") "CASH" else if(mode == "CASH") "UPI" else "NEFT" },
                        modifier = Modifier.weight(1f)) { Text(mode, fontSize = 12.sp) }
                    Spacer(Modifier.width(5.dp))
                    OutlinedTextField(ref, { ref = it }, label = { Text("UTR / Ref") }, modifier = Modifier.weight(1.4f), singleLine = true)
                }
                val amt = amount.toDoubleOrNull() ?: 0.0
                if(amt > d.outstanding + 0.5 && !onAccount) Text(
                    "\u26a0 more than the outstanding - the rest will sit as unapplied",
                    fontSize = 10.sp, color = Color(0xFFB26A00))
            } },
            confirmButton = { TextButton(onClick = {
                val amt = amount.toDoubleOrNull() ?: 0.0
                if(amt <= 0.0) { Toast.makeText(ctx, "Enter an amount", Toast.LENGTH_SHORT).show(); return@TextButton }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        saveGrnPayment(ctx, GrnPayment(0L, if(onAccount) 0L else grnId, d.distributor,
                            System.currentTimeMillis(), amt, mode, ref.trim(), "", if(onAccount) "ON_ACCOUNT" else "CHALLAN"))
                    }
                    paying = null; reload++
                    Toast.makeText(ctx, "Payment recorded", Toast.LENGTH_SHORT).show()
                }
            }) { Text("SAVE") } },
            dismissButton = { TextButton(onClick = { paying = null }) { Text("CANCEL") } })
    }

    LazyColumn(Modifier.padding(14.dp)) {
        item {
            Text("SUPPLIER PAYMENTS", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if(!duesLoaded) LoadingRow("Reading the challans...")
            Text("\u20b9" + inr(totalDue) + " owed to " + dues.count { it.outstanding > 0.5 } + " distributor(s)",
                fontSize = 12.sp, color = if(totalDue > 0.5) Color.Red else Color.Gray)
            Spacer(Modifier.height(8.dp))
        }
        if(dues.isEmpty()) item {
            Text("No challans yet.", fontSize = 13.sp, color = Color.Gray)
            Text("Dues appear the moment you receive stock: Stock \u2192 Received \u2192 a GRN against a distributor's challan. " +
                 "Until then there is nothing owed and nothing to pay.",
                fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 2.dp))
        }
        items(dues, key = { it.distributor }) { d ->
            Row(Modifier.fillMaxWidth().clickable { paying = d }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.distributor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(d.grns.toString() + " challan(s)  \u00b7  billed \u20b9" + inr(d.billed) +
                         (if(d.unapplied > 0.5) "  \u00b7  \u20b9" + inr(d.unapplied) + " unapplied" else ""),
                        fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                    if(d.oldestMs > 0) Text(d.ageDays.toString() + " days since the oldest challan" +
                        (if(d.overdue) "  \u00b7  past " + d.creditDays + " days" else ""),
                        fontSize = 10.sp, color = if(d.overdue) Color.Red else Color.Gray)
                    if(d.overLimit) Text("\u26a0 over the credit limit of \u20b9" + inr(d.creditLimit), fontSize = 10.sp, color = Color(0xFFB26A00))
                }
                Text("\u20b9" + inr(d.outstanding), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = if(d.outstanding > 0.5) Color.Red else Color(0xFF2E7D32))
            }
            Divider(color = Color(0x14000000))
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

fun loadGrnsFor(ctx: Context, distributor: String): List<Pair<Long, String>> {
    val out = mutableListOf<Pair<Long, String>>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id, IFNULL(no,''), IFNULL(date,''), IFNULL(total,0) FROM grn " +
            "WHERE distributor = ? AND IFNULL(total,0) > 0 ORDER BY createdAt DESC", arrayOf(distributor)).use { c ->
            while(c.moveToNext()) out.add(c.getLong(0) to (c.getString(1) + "  \u00b7  " + c.getString(2) + "  \u00b7  \u20b9" + inr(c.getDouble(3))))
        }
    } catch(e: Exception) { }
    return out
}

// ---------------------------------------------------------------- import screen
@Composable
fun ImportScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<ImportResult?>(null) }
    var progress by remember { mutableStateOf(0 to 0) }
    var fileName by remember { mutableStateOf("") }

    Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
        Text("IMPORT", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Bring a sales register from another billing system, so the shop starts with history instead of an empty screen.",
            fontSize = 12.sp, color = Color.Gray)

        Card(Modifier.padding(vertical = 8.dp)) { Column(Modifier.padding(12.dp)) {
            Text("1. Choose the file", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("An .xlsx with a Bill Number column. Nothing is written until you press IMPORT.",
                fontSize = 11.sp, color = Color.Gray)
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/octet-stream"))
                }
                launchPicker(ctx, intent, MainActivity.RC_IMPORT) { uri ->
                    if(uri == null) return@launchPicker
                    busy = true; done = null; plan = null
                    scope.launch {
                        val p = withContext(Dispatchers.IO) {
                            try { buildImportPlan(readXlsxRows(ctx, uri)) }
                            catch(e: Exception) { ImportPlan(error = "Could not read the file: " + (e.message ?: "unknown")) }
                        }
                        fileName = uri.lastPathSegment ?: ""
                        plan = p; busy = false
                    }
                }
            }, enabled = !busy) { Text("PICK A FILE") }
            if(fileName.isNotBlank()) Text(fileName, fontSize = 10.sp, color = Color.Gray, maxLines = 1)
        }}

        val p = plan
        if(p != null && p.error.isNotBlank()) {
            Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Column(Modifier.padding(12.dp)) {
                Text("That file cannot be imported", fontWeight = FontWeight.Bold, color = Color.Red, fontSize = 14.sp)
                Text(p.error, fontSize = 12.sp)
                Text("A sales register needs a header row with Bill Number, Product Name and Product Value.",
                    fontSize = 11.sp, color = Color.Gray)
            }}
        }

        if(p != null && p.error.isBlank()) {
            Card(Modifier.padding(vertical = 8.dp)) { Column(Modifier.padding(12.dp)) {
                Text("2. Check what was found", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                val line: @Composable (String, String, Color) -> Unit = { k, v, col ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(k, fontSize = 12.sp, color = Color.Gray)
                        Text(v, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = col)
                    }
                }
                line("Bills", p.bills.size.toString(), Color(0xFF1A1A1A))
                line("Lines", p.lines.toString(), Color(0xFF1A1A1A))
                line("Customers", p.customers.toString(), Color(0xFF1A1A1A))
                line("Products", p.products.toString(), Color(0xFF1A1A1A))
                line("Value", "\u20b9" + inr(p.value), Color(0xFF1A1A1A))
                if(p.dupSerials.isNotEmpty()) line("Duplicate serials", p.dupSerials.size.toString(), Color(0xFFB26A00))
                if(p.zeroValue > 0) line("Zero-value lines", p.zeroValue.toString(), Color(0xFFB26A00))
                if(p.noBrand > 0) line("Without a brand", p.noBrand.toString() + " (kept as OTHER)", Color(0xFFB26A00))
                Spacer(Modifier.height(6.dp))
                Text("Bills keep their own numbers. Payment is marked IMPORTED - the register does not say how it was paid, so nothing is guessed and nothing is shown as owed.",
                    fontSize = 10.sp, color = Color.Gray)
                if(p.dupSerials.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Duplicate serials kept (both sales stay)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB26A00))
                    p.dupSerials.take(12).forEach { Text(it, fontSize = 10.sp, color = Color.Gray) }
                    if(p.dupSerials.size > 12) Text("and " + (p.dupSerials.size - 12) + " more", fontSize = 10.sp, color = Color.Gray)
                }
                Spacer(Modifier.height(8.dp))
                if(busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(progress.first.toString() + " of " + progress.second, fontSize = 11.sp, color = Color.Gray)
                } else Button(onClick = {
                    busy = true; progress = 0 to p.bills.size
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            try { runImport(ctx, prefs, p) { a, b -> progress = a to b } }
                            catch(e: Exception) { ImportResult(message = "Import failed: " + (e.message ?: "unknown")) }
                        }
                        withContext(Dispatchers.IO) { rebuildCustomersFromBills(ctx); rebuildSalesDay(ctx) }
                        done = res; busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("IMPORT " + p.bills.size + " BILLS") }
            }}
        }

        val d = done
        if(d != null) {
            Card(Modifier.padding(vertical = 8.dp)) { Column(Modifier.padding(12.dp)) {
                Text("3. Done", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF2E7D32))
                Text(d.message, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                Text("Open Bills to see the history, and Customers to see them grouped.", fontSize = 11.sp, color = Color.Gray)
                if(d.failed > 0) Text("Some rows failed. Run the import again - the bills that landed are skipped.", fontSize = 11.sp, color = Color(0xFFB26A00))
            }}
        }
        Spacer(Modifier.height(40.dp))
    }
}

// ---------------------------------------------------------------- finance screen
// What the lenders owe the shop, and where each loan stands.
@Composable
fun FinanceScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("PENDING") }
    var openLoan by remember { mutableStateOf<FinanceRec?>(null) }
    var openBill by remember { mutableStateOf<Long?>(null) }
    var loadedOnce by remember { mutableStateOf(false) }
    val loans by produceState(initialValue = emptyList<FinanceRec>(), reload) {
        value = withContext(Dispatchers.IO) {
            loadWithRetry("finance", emptyList<FinanceRec>()) { loadFinance(ctx) }
        }
        loadedOnce = true
    }
    val shown = if(filter == "ALL") loans else loans.filter { it.status == filter }
    val pending = loans.filter { it.status == "PENDING" }.sumOf { it.financed }

    if(openLoan != null) {
        val f = openLoan!!
        var status by remember(f.ms) { mutableStateOf(f.status) }
        var note by remember(f.ms) { mutableStateOf(f.note) }
        var utr by remember(f.ms) { mutableStateOf(f.settlementUtr) }
        var bank by remember(f.ms) { mutableStateOf("") }
        var credited by remember(f.ms) { mutableStateOf(if(f.receivedAmt > 0) f.receivedAmt.toString() else f.financed.toString()) }
        var dateTxt by remember(f.ms) { mutableStateOf(f.settledDate.ifBlank {
            SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date()) }) }
        var batch by remember(f.ms) { mutableStateOf(false) }
        var picked by remember(f.ms) { mutableStateOf(setOf(f.ms)) }
        val pendingLoans = loans.filter { it.status == "PENDING" }
        val allocated = loans.filter { picked.contains(it.ms) }.sumOf { it.financed }

        AlertDialog(
            onDismissRequest = { openLoan = null },
            title = { Text(f.lender.ifBlank { "Loan" }) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(f.inv + "  \u00b7  " + f.date, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(f.buyer + "  \u00b7  " + f.phone, fontSize = 12.sp, color = Color.Gray)
                Spacer(Modifier.height(6.dp))
                // what the Delivery Order said, read-only
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Disbursement per DO", fontSize = 12.sp); Text("\u20b9" + inr(f.financed), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Down payment collected", fontSize = 12.sp); Text("\u20b9" + inr(f.downCash + f.downCard + f.downUpi), fontSize = 12.sp) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Loan / App ID", fontSize = 12.sp); Text(f.loanId.ifBlank { "\u2014" }, fontSize = 12.sp) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Tenure", fontSize = 12.sp); Text(f.tenure.toString() + " months", fontSize = 12.sp) }
                if(f.settlementUtr.isNotBlank()) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Settled by UTR", fontSize = 12.sp, color = Color(0xFF2E7D32))
                    Text(f.settlementUtr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                }
                Spacer(Modifier.height(8.dp))
                Text("Status", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                listOf("PENDING", "SETTLED", "CANCELLED", "DOA").forEach { st ->
                    val on = status == st
                    OutlinedButton(onClick = { status = st }, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(st, fontSize = 12.sp, color = if(on) Color.White else Color.Black)
                    }
                }

                if(status == "SETTLED") {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { batch = false; picked = setOf(f.ms) }, modifier = Modifier.weight(1f).padding(end = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if(!batch) Color(0xFF1565C0) else Color.Transparent)) {
                            Text("ONE LOAN", fontSize = 11.sp, color = if(!batch) Color.White else Color.Black)
                        }
                        OutlinedButton(onClick = { batch = true }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if(batch) Color(0xFF1565C0) else Color.Transparent)) {
                            Text("BATCH (TA)", fontSize = 11.sp, color = if(batch) Color.White else Color.Black)
                        }
                    }
                    OutlinedTextField(utr, { utr = it.uppercase() }, label = { Text("UTR / Transaction ID") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(bank, { bank = it }, label = { Text("Bank") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(Modifier.fillMaxWidth()) {
                        OutlinedTextField(credited, { credited = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Amount credited \u20b9") }, modifier = Modifier.weight(1f), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Spacer(Modifier.width(5.dp))
                        OutlinedTextField(dateTxt, { dateTxt = it }, label = { Text("Date") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    if(batch) {
                        Text("Which loans does this TA cover?", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        pendingLoans.take(40).forEach { l ->
                            val on = picked.contains(l.ms)
                            Row(Modifier.fillMaxWidth().clickable {
                                picked = if(on) picked - l.ms else picked + l.ms
                            }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = on, onCheckedChange = { picked = if(on) picked - l.ms else picked + l.ms })
                                Column(Modifier.weight(1f)) {
                                    Text(l.lender + "  " + l.loanId, fontSize = 11.sp, maxLines = 1)
                                    Text(l.inv, fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                                }
                                Text("\u20b9" + inr(l.financed), fontSize = 11.sp)
                            }
                        }
                        val cred = credited.toDoubleOrNull() ?: 0.0
                        Text("Allocated \u20b9" + inr(allocated) + " of \u20b9" + inr(cred), fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, color = if(Math.abs(allocated - cred) < 0.5) Color(0xFF2E7D32) else Color.Red)
                        if(Math.abs(allocated - cred) >= 0.5) Text("The credit must equal the loans it covers, or it will not save.",
                            fontSize = 10.sp, color = Color.Red)
                    } else {
                        val cred = credited.toDoubleOrNull() ?: 0.0
                        val gap = cred - f.financed
                        Text(
                            if(Math.abs(gap) < 0.5) "\u2713 matches the Delivery Order"
                            else if(gap < 0) "\u26a0 short by \u20b9" + inr(-gap) + " - dealer interest subsidy and fees, recorded as a cost"
                            else "\u26a0 \u20b9" + inr(gap) + " more than the DO - check before saving",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if(Math.abs(gap) < 0.5) Color(0xFF2E7D32) else Color(0xFFB26A00))
                    }
                }

                if(status == "CANCELLED" || status == "DOA") {
                    Spacer(Modifier.height(6.dp))
                    listOf("Customer refused", "Loan rejected", "Product returned", "DOA - box opened",
                           "DO reissued").forEach { r ->
                        OutlinedButton(onClick = { note = r }, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if(note == r) Color(0xFFB26A00) else Color.Transparent)) {
                            Text(r, fontSize = 11.sp, color = if(note == r) Color.White else Color.Black)
                        }
                    }
                    OutlinedTextField(note, { note = it }, label = { Text(if(status == "DOA") "Note, with the replacement IMEI" else "Reason / note") },
                        modifier = Modifier.fillMaxWidth())
                    Text(if(status == "DOA") "The lender cancels this loan and books a new one against the replacement unit."
                         else "Cancelled with the lender - do not leave a live loan against a returned product.",
                        fontSize = 10.sp, color = Color.Gray)
                }
            } },
            confirmButton = { TextButton(onClick = {
                val cred = credited.toDoubleOrNull() ?: 0.0
                if(status == "SETTLED" && utr.isBlank()) {
                    Toast.makeText(ctx, "A UTR is needed to mark money as received", Toast.LENGTH_LONG).show(); return@TextButton
                }
                if(status == "SETTLED" && batch && Math.abs(allocated - cred) >= 0.5) {
                    Toast.makeText(ctx, "The credit does not match the loans it covers", Toast.LENGTH_LONG).show(); return@TextButton
                }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        try {
                            val dbh = db(ctx).writableDatabase
                            if(status == "SETTLED") {
                                val cv = android.content.ContentValues()
                                cv.put("utr", utr.trim()); cv.put("bank", bank.trim()); cv.put("date", dateTxt.trim())
                                cv.put("amount", cred); cv.put("mode", if(batch) "TA" else "SINGLE")
                                cv.put("note", note); cv.put("createdMs", System.currentTimeMillis())
                                dbh.insertWithOnConflict("settlements", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                                val targets = if(batch) picked else setOf(f.ms)
                                for(t in targets) {
                                    dbh.execSQL("UPDATE finance SET status='SETTLED', settlementUtr=?, receivedAmt=?, settledDate=? WHERE ms=?",
                                        arrayOf(utr.trim(), cred.toString(), dateTxt.trim(), t.toString()))
                                }
                            } else {
                                dbh.execSQL("UPDATE finance SET status=?, note=? WHERE ms=?",
                                    arrayOf(status, note, f.ms.toString()))
                            }
                        } catch(e: Exception) { }
                    }
                    openLoan = null; reload++
                    Toast.makeText(ctx, if(status == "SETTLED") "Settled - UTR " + utr.trim() else "Loan marked " + status,
                        Toast.LENGTH_SHORT).show()
                }
            }) { Text("SAVE") } },
            dismissButton = { TextButton(onClick = { openLoan = null }) { Text("CANCEL") } })
    }

    // the loan sheet and the bill behind it
    if(openBill != null) BillSheet(openBill!!, onClose = { openBill = null }, onChanged = { reload++ })

    LazyColumn(Modifier.padding(14.dp)) {
        item { Column {
        Text("FINANCE", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(loans.size.toString() + " loan(s)  \u00b7  \u20b9" + inr(pending) + " awaited from lenders", fontSize = 12.sp, color = Color.Gray)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState())) {
            listOf("PENDING" to "Awaited", "SETTLED" to "Settled", "CANCELLED" to "Cancelled", "DOA" to "DOA", "ALL" to "All").forEach { (id, label) ->
                val on = filter == id
                OutlinedButton(onClick = { filter = id }, modifier = Modifier.padding(end = 6.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                    Text(label, fontSize = 11.sp, maxLines = 1, color = if(on) Color.White else Color.Black)
                }
            }
        }
        LoadErrorNote("finance")
        if(!loadedOnce) SkeletonRows(5)
        if(shown.isEmpty() && loadedOnce) {
            Text(if(filter == "ALL") "No loans yet." else "Nothing " + filter.lowercase() + " right now.",
                fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
            Text(if(loans.isEmpty())
                    "A loan appears here the moment a bill is paid by finance. Open Billing, tick Paid by finance, and enter the disbursement from the Delivery Order."
                 else "Switch to Awaited to see the money the lenders still owe you.",
                fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.height(6.dp))
        } }
        items(shown) { f ->
            Row(Modifier.fillMaxWidth().clickable { openLoan = f }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.lender.ifBlank { "Lender" }, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(f.inv + "  \u00b7  " + f.buyer + "  \u00b7  " + f.date, fontSize = 11.sp, color = Color.Gray, maxLines = 1)
                    Text(f.tenure.toString() + " months" + (if(f.loanId.isNotBlank()) "  \u00b7  " + f.loanId else ""), fontSize = 10.sp, color = Color.Gray, maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("\u20b9" + inr(f.financed), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(f.status, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        color = if(f.status == "SETTLED") Color(0xFF2E7D32) else if(f.status == "PENDING") Color(0xFF1565C0) else Color.Red)
                }
            }
            Divider(color = Color(0x14000000))
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// ---------------------------------------------------------------- customer matrix
// Spend down, recency across. The question a list answers badly is "how many of my good
// customers have gone quiet", and that is one glance here. Tapping a cell names them.
@Composable
fun CrmMatrix(rows: List<CustomerRow>, now: Long, onOpen: (String) -> Unit) {
    val valueLabels = listOf("\u20b91L+", "\u20b950k-1L", "\u20b925-50k", "\u20b910-25k", "under 10k")
    val recLabels = listOf("30 days", "3 m", "6 m", "1 y", "older")
    fun bandOf(v: Double): Int = when {
        v >= 100000.0 -> 0
        v >= 50000.0 -> 1
        v >= 25000.0 -> 2
        v >= 10000.0 -> 3
        else -> 4
    }
    fun recOf(lastMs: Long): Int {
        val d = (now - lastMs) / 86400000.0
        return when {
            d <= 30 -> 0
            d <= 90 -> 1
            d <= 180 -> 2
            d <= 365 -> 3
            else -> 4
        }
    }
    // spendFy is what they have spent this financial year, which is what the bands mean
    val grid = remember(rows) {
        val g = Array(5) { IntArray(5) }
        for(r in rows) g[bandOf(r.spendFy)][recOf(r.lastMs)]++
        g
    }
    var pick by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("SPEND \u2193 / LAST \u2192", fontSize = 9.sp, fontWeight = FontWeight.Bold,
                color = Color.Gray, modifier = Modifier.weight(1.5f))
            recLabels.forEach { c ->
                Text(c, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray,
                    modifier = Modifier.weight(1f))
            }
        }
        Divider()
        valueLabels.forEachIndexed { v, label ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 10.sp, modifier = Modifier.weight(1.5f), maxLines = 1)
                for(c in 0..4) {
                    val n = grid[v][c]
                    Text(if(n == 0) "\u2013" else n.toString(), fontSize = 10.sp,
                        color = if(n == 0) Color.Gray else Color(0xFF1A1A1A),
                        fontWeight = if(c <= 1 && v <= 1 && n > 0) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f).clickable(enabled = n > 0) { pick = v to c })
                }
            }
            Divider(color = Color(0x14000000))
        }
        Text("Tap a number to see who they are. Top left is your best, most recent buyers.",
            fontSize = 9.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
    }

    if(pick != null) {
        val (v, c) = pick!!
        val people = rows.filter { bandOf(it.spendFy) == v && recOf(it.lastMs) == c }
            .sortedByDescending { it.spendFy }
        AlertDialog(
            onDismissRequest = { pick = null },
            title = { Text(valueLabels[v] + "  \u00b7  " + recLabels[c], fontSize = 15.sp) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp)) {
                Text(people.size.toString() + " customer(s)", fontSize = 11.sp, color = Color.Gray)
                people.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { pick = null; onOpen(r.phone) }.padding(vertical = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(if(r.name.isBlank()) r.phone else r.name, fontSize = 13.sp, maxLines = 1)
                            Text(r.phone + "  \u00b7  " + r.bills + " bill(s)", fontSize = 10.sp, color = Color.Gray)
                        }
                        Text("\u20b9" + inr(r.spendFy), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Divider(color = Color(0x0F000000))
                }
            } },
            confirmButton = { TextButton(onClick = { pick = null }) { Text("CLOSE") } }
        )
    }
}

// ---------------------------------------------------------------- CRM screen
@Composable
fun CrmScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE) }
    var reload by remember { mutableStateOf(0) }
    val rows by produceState(initialValue = emptyList<CustomerRow>(), reload) {
        value = withContext(Dispatchers.IO) { loadCustomerRows(ctx) }
    }
    var custLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(rows) { if(rows.isNotEmpty()) custLoaded = true }
    var q by rememberSaveable { mutableStateOf("") }
    var seg by rememberSaveable { mutableStateOf("all") }
    var summary by rememberSaveable { mutableStateOf(prefBool(prefs, "crmSummary", false)) }
    var crmMatrix by rememberSaveable { mutableStateOf(false) }
    var showSegments by remember { mutableStateOf(false) }
    var openPhone by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var addName by remember { mutableStateOf("") }
    var addPhone by remember { mutableStateOf("") }
    var addAddr by remember { mutableStateOf("") }
    var addGst by remember { mutableStateOf("") }
    var addAddr2 by remember { mutableStateOf("") }
    var addLandmark by remember { mutableStateOf("") }
    var addPincode by remember { mutableStateOf("") }
    var addState by remember { mutableStateOf("") }

    val now = System.currentTimeMillis()
    val fyStart = remember { fyStartMs() }
    val monthStart = remember {
        Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
    }
    val dueCount = rows.count { it.due > 0.5 }
    val repeatCount = rows.count { it.bills > 1 }
    val dormantCount = rows.count { it.lastMs > 0 && now - it.lastMs > 90L * 86400000L }
    val newCount = rows.count { it.firstMs >= monthStart }
    val toCollect = rows.sumOf { it.due }

    // what each segment means, in one place
    val segmentRows: List<CustomerRow> = when(seg) {
        "due" -> rows.filter { it.due > 0.5 }.sortedByDescending { it.due }
        "top" -> rows.filter { it.spendFy > 0.5 }.sortedByDescending { it.spendFy }
        "repeat" -> rows.filter { it.bills > 1 }.sortedByDescending { it.bills }
        "new" -> rows.filter { it.firstMs >= monthStart }.sortedByDescending { it.firstMs }
        "dormant" -> rows.filter { it.lastMs > 0 && now - it.lastMs > 90L * 86400000L }.sortedBy { it.lastMs }
        "finance" -> rows.filter { it.financed }.sortedByDescending { it.spend }
        "gst" -> rows.filter { it.gst.isNotBlank() }.sortedByDescending { it.spend }
        "lost" -> rows.filter { it.lastMs > 0 && now - it.lastMs > 365L * 86400000L }.sortedBy { it.lastMs }
        else -> rows.sortedBy { it.name.lowercase() }
    }
    val shown = segmentRows.filter { r ->
        q.isBlank() || (r.name + " " + r.phone + " " + r.gst).lowercase().contains(q.trim().lowercase())
    }

    if(showAdd) AlertDialog(
        onDismissRequest = { showAdd = false },
        title = { Text("Add a customer") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 460.dp)) {
            Text("Same fields as the billing screen.", fontSize = 11.sp, color = Color.Gray)
            OutlinedTextField(addName, { addName = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(addAddr, { addAddr = it }, label = { Text("Address Line 1") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(addAddr2, { addAddr2 = it }, label = { Text("Address Line 2") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(addLandmark, { addLandmark = it }, label = { Text("Landmark") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(addPincode, { addPincode = it.filter { ch -> ch.isDigit() } }, label = { Text("Pincode") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(addPhone, { addPhone = it.filter { ch -> ch.isDigit() } }, label = { Text("Phone") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Row {
                OutlinedTextField(addGst, { addGst = it.uppercase() }, label = { Text("GSTIN") }, modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(5.dp))
                OutlinedTextField(addState, { addState = it.filter { ch -> ch.isDigit() }.take(2) }, label = { Text("State Code") },
                    modifier = Modifier.weight(0.6f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text("The phone number is the key: one number, one customer.", fontSize = 11.sp, color = Color.Gray)
        } },
        confirmButton = { TextButton(onClick = {
            if(addPhone.trim().length < 6 || addName.isBlank()) {
                Toast.makeText(ctx, "A phone number and a name are needed", Toast.LENGTH_SHORT).show(); return@TextButton
            }
            scope.launch {
                withContext(Dispatchers.IO) {
                    upsertCustomer(ctx, BuyerInfo(addName.trim(), addAddr, addAddr2, addLandmark,
                        addPincode, addPhone.trim(), addGst.trim(), addState), System.currentTimeMillis())
                }
                showAdd = false; addName = ""; addPhone = ""; addAddr = ""; addGst = ""
                addAddr2 = ""; addLandmark = ""; addPincode = ""; addState = ""
                Toast.makeText(ctx, "Customer added", Toast.LENGTH_SHORT).show(); reload++
            }
        }) { Text("SAVE") } },
        dismissButton = { TextButton(onClick = { showAdd = false }) { Text("CANCEL") } })

    if(openPhone != null) {
        CustomerPage(openPhone!!, prefs, onBack = { openPhone = null }, onChanged = { reload++ })
        return
    }

    LazyColumn(Modifier.padding(14.dp)) {
        item { Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("CUSTOMERS", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = {
                summary = !summary
                prefs.edit().putBoolean("crmSummary", summary).apply()
            }, modifier = Modifier.padding(end = 6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                Text(if(summary) "\u25a6" else "\u2630", fontSize = 16.sp)
            }
            Button(onClick = { showAdd = true }) { Text("+ ADD", fontSize = 12.sp) }
        }

        if(summary) {
            Card(Modifier.fillMaxWidth().padding(top = 8.dp)) { Row(Modifier.padding(12.dp)) {
                Text(rows.size.toString() + " customers  \u00b7  " + rows.count { it.gst.isNotBlank() } + " with GSTIN  \u00b7  \u20b9" +
                     inr(toCollect) + " to collect", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }}
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                CrmTile("Customers", rows.size.toString(), Color(0xFF1A1A1A), Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                CrmTile("New this month", newCount.toString(), Color(0xFF1565C0), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                CrmTile("Repeat buyers", repeatCount.toString(), Color(0xFF2E7D32), Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                CrmTile("Dormant 90d", dormantCount.toString(), Color(0xFFB26A00), Modifier.weight(1f))
            }
        }

        OutlinedTextField(q, { q = it }, label = { Text("Search name, phone or GSTIN") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true)

        // three that cover most of the day, and a sheet for the rest with what each one means
        if(showSegments) AlertDialog(
            onDismissRequest = { showSegments = false },
            title = { Text("Show customers") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(
                    Triple("top", "Top", "spend this financial year"),
                    Triple("top", "Top", "spend this financial year"),
                    Triple("repeat", "Repeat", repeatCount.toString() + " - more than one bill"),
                    Triple("new", "New", newCount.toString() + " - first purchase this month"),
                    Triple("dormant", "Dormant", dormantCount.toString() + " - nothing in 90 days"),
                    Triple("finance", "Finance", "bought on EMI"),
                    Triple("gst", "GSTIN", "the B2B list for returns"),
                    Triple("lost", "Lost", "nothing in a year"),
                    Triple("all", "All", rows.size.toString() + " - everyone, A to Z")
                ).forEach { (id, label, desc) ->
                    val on = seg == id
                    Row(Modifier.fillMaxWidth().clickable { seg = id; showSegments = false }
                        .background(if(on) Color(0xFFE8EDE8) else Color.Transparent).padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if(on) "\u25cf" else "\u25cb", fontSize = 14.sp, color = Color(0xFF2E7D32), modifier = Modifier.padding(end = 8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(desc, fontSize = 10.sp, color = Color.Gray)
                        }
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { showSegments = false }) { Text("CLOSE") } })

        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("top" to "Top", "all" to "All").forEach { (id, label) ->
                val on = seg == id
                OutlinedButton(onClick = { seg = id }, modifier = Modifier.padding(end = 6.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                    Text(label, fontSize = 11.sp, maxLines = 1, color = if(on) Color.White else Color.Black)
                }
            }
            Spacer(Modifier.weight(1f))
            // the current one is named, so a sheet selection never leaves you guessing
            val segLabel = when(seg) {
                "due" -> "Due"; "top" -> "Top"; "repeat" -> "Repeat"; "new" -> "New"
                "dormant" -> "Dormant"; "finance" -> "Finance"; "gst" -> "GSTIN"; "lost" -> "Lost"; else -> "All"
            }
            if(seg != "due" && seg != "top" && seg != "all") Text(segLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
            TextButton(onClick = { crmMatrix = !crmMatrix },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text(if(crmMatrix) "LIST" else "MATRIX", fontSize = 11.sp,
                    color = if(crmMatrix) Color(0xFF2E7D32) else Color(0xFF1A1A1A))
            }
            TextButton(onClick = { showSegments = true }) { Text("MORE \u25be", fontSize = 11.sp) }
        }

        } }
        item { LoadErrorNote("customers") }
        if(rows.isEmpty() && !custLoaded) {
            // still reading: the skeleton stands alone, and no empty state is claimed until we know
            item { SkeletonRows(8) }
        } else if(crmMatrix && rows.isNotEmpty()) {
            item { CrmMatrix(rows, now) { phone -> openPhone = phone } }
        } else if(rows.isEmpty() && custLoaded) {
            item { Column {
                Text("No customers yet.", fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 12.dp))
                Text("They appear here as soon as a bill is made with a phone number.", fontSize = 12.sp, color = Color.Gray)
            } }
        } else if(shown.isEmpty()) {
            item { Text(if(q.isNotBlank()) "Nothing matches \"" + q.trim() + "\"" else "Nobody in this segment.", fontSize = 13.sp,
                color = Color.Gray, modifier = Modifier.padding(top = 12.dp)) }
        } else if(seg == "all" && q.isBlank()) {
            // A to Z, with the biggest spenders first inside each letter
            val byLetter = shown.groupBy { if(it.name.isBlank()) "#" else it.name.trim().first().uppercase() }
                .toList().sortedBy { it.first }
            byLetter.forEach { (letter, people) ->
                item { Text(letter, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046),
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFE8EDE8)).padding(vertical = 5.dp, horizontal = 8.dp)) }
                items(people.sortedByDescending { it.spend }.take(120)) { r -> CustomerRowView(r) { openPhone = r.phone } }
            }
        } else {
            val heading = when(seg) {
                "due" -> "NEEDS ATTENTION  \u00b7  " + shown.size + " customer(s)  \u00b7  \u20b9" + inr(shown.sumOf { it.due })
                "top" -> "TOP CUSTOMERS  \u00b7  this financial year"
                "repeat" -> "REPEAT BUYERS  \u00b7  more than one bill"
                "new" -> "NEW THIS MONTH"
                "dormant" -> "DORMANT  \u00b7  nothing in 90 days"
                "finance" -> "BOUGHT ON FINANCE"
                "gst" -> "WITH GSTIN  \u00b7  the B2B list"
                "lost" -> "LOST  \u00b7  nothing in a year"
                else -> ""
            }
            if(heading.isNotBlank())
                item { Text(heading, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp)) }
            items(shown.take(300)) { r -> CustomerRowView(r) { openPhone = r.phone } }
        }
        item {
            Text(shown.size.toString() + " of " + rows.size + " customer(s) \u00b7 tap a row for the full history",
                fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
fun CustomerRowView(r: CustomerRow, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.name.ifBlank { "\u2014" }, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(r.phone + (if(r.lastMs > 0) "  \u00b7  " + SimpleDateFormat("dd-MMM", Locale.ENGLISH).format(Date(r.lastMs)) else ""),
                fontSize = 11.sp, color = Color.Gray, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("\u20b9" + inr(r.spend), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if(r.due > 0.5) Text("DUE \u20b9" + inr(r.due), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Red)
            else if(r.bills > 1) Text(r.bills.toString() + " bills", fontSize = 10.sp, color = Color.Gray)
        }
        Text("\u203a", fontSize = 18.sp, color = Color.Gray, modifier = Modifier.padding(start = 6.dp))
    }
    Divider(color = Color(0x14000000))
}

@Composable
fun CrmTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(modifier) { Column(Modifier.padding(10.dp)) {
        Text(label, fontSize = 11.sp, color = Color.Gray)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }}
}

// One customer, the whole relationship: what they bought, how they paid, what they owe.
@Composable
fun CustomerPage(phone: String, prefs: android.content.SharedPreferences, onBack: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    val row by produceState(initialValue = null as CustomerRow?, reload) {
        value = withContext(Dispatchers.IO) { loadCustomerRows(ctx).firstOrNull { it.phone == phone } }
    }
    val bills by produceState(initialValue = emptyList<CustomerBill>(), reload) {
        value = withContext(Dispatchers.IO) { billsForPhone(ctx, phone) }
    }
    var askPin by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var editName by remember { mutableStateOf(false) }
    var nameText by remember { mutableStateOf("") }

    if(askPin) AlertDialog(
        onDismissRequest = { askPin = false; pin = "" },
        title = { Text("Owner PIN") },
        text = { Column {
            Text("Changing a customer's name needs the owner PIN.", fontSize = 12.sp, color = Color.Gray)
            OutlinedTextField(pin, { pin = it.filter { ch -> ch.isDigit() } }, label = { Text("PIN") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        } },
        confirmButton = { TextButton(onClick = {
            if(pinMatches(prefs, pin)) { askPin = false; pin = ""; editName = true; nameText = row?.name ?: "" }
            else { Toast.makeText(ctx, "Wrong PIN", Toast.LENGTH_SHORT).show() }
        }) { Text("UNLOCK") } },
        dismissButton = { TextButton(onClick = { askPin = false; pin = "" }) { Text("CANCEL") } })

    if(editName) AlertDialog(
        onDismissRequest = { editName = false },
        title = { Text("Customer name") },
        text = { OutlinedTextField(nameText, { nameText = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true) },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    try { db(ctx).writableDatabase.execSQL("UPDATE customers SET name=? WHERE phone=?", arrayOf(nameText.trim(), phone)) } catch(e: Exception) { }
                }
                editName = false; onChanged(); reload++
                Toast.makeText(ctx, "Name updated", Toast.LENGTH_SHORT).show()
            }
        }) { Text("SAVE") } },
        dismissButton = { TextButton(onClick = { editName = false }) { Text("CANCEL") } })

    val r = row
    Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("\u2039", fontSize = 22.sp, modifier = Modifier.clickable { onBack() }.padding(end = 8.dp))
            Text(r?.name?.ifBlank { phone } ?: phone, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        }
        Text(phone + (if((r?.gst ?: "").isNotBlank()) "  \u00b7  " + r!!.gst else ""), fontSize = 12.sp, color = Color.Gray)
        if(r != null) {
            val addr = listOf(r.addr1, r.addr2, r.lmk, r.pin, r.state).filter { it.isNotBlank() }.joinToString(", ")
            if(addr.isNotBlank()) Text(addr, fontSize = 11.sp, color = Color.Gray)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                CrmTile("Total spent", "\u20b9" + inr(r.spend), Color(0xFF1A1A1A), Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                CrmTile("Bills", r.bills.toString(), Color(0xFF1A1A1A), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                CrmTile("Outstanding", if(r.due > 0.5) "\u20b9" + inr(r.due) else "\u2014", if(r.due > 0.5) Color.Red else Color.Gray, Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                CrmTile("Since", if(r.firstMs > 0) SimpleDateFormat("MMM yyyy", Locale.ENGLISH).format(Date(r.firstMs)) else "\u2014",
                    Color(0xFF2E7D32), Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        if(bills.size > 1) {
            val oldest = bills.minByOrNull { it.ms }!!; val newest = bills.maxByOrNull { it.ms }!!
            val spanDays = ((newest.ms - oldest.ms) / 86400000L).toInt()
            val every = if(spanDays > 0) spanDays / (bills.size - 1) else 0
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(10.dp)) {
                Text("THE PATTERN", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                Text(bills.size.toString() + " bills over " + (if(spanDays > 0) spanDays.toString() + " days" else "one day") +
                     (if(every > 0) "  \u00b7  roughly every " + every + " days" else ""),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("First " + oldest.date + "  \u00b7  last " + newest.date, fontSize = 11.sp, color = Color.Gray)
                if(newest.ms < System.currentTimeMillis() - 90L * 86400000L)
                    Text("Nothing in 90 days - worth a call.", fontSize = 11.sp, color = Color(0xFFB26A00), fontWeight = FontWeight.Bold)
            }}
            Spacer(Modifier.height(8.dp))
        }
        Text("BILL HISTORY", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
        Divider(Modifier.padding(vertical = 4.dp))
        if(bills.isEmpty()) Column {
            Text("Nothing recorded for this customer yet.", fontSize = 13.sp, color = Color.Gray)
            Text("Their bills and khata entries appear here once they buy something.",
                fontSize = 12.sp, color = Color.Gray)
        }
        bills.forEach { b ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(b.date, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("\u20b9" + inr(b.total), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                val isFirst = bills.size > 1 && b.ms == bills.minByOrNull { it.ms }!!.ms
                val isLast = bills.size > 1 && b.ms == bills.maxByOrNull { it.ms }!!.ms
                if(isFirst || isLast) Text((if(isFirst) "First purchase" else "") +
                    (if(isFirst && isLast) "  \u00b7  " else "") + (if(isLast) "Most recent" else ""),
                    fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                Text(b.inv + (if(b.items.isBlank()) "" else "  \u00b7  " + b.items), fontSize = 11.sp, color = Color(0xFF1565C0), maxLines = 2)
                val modes = mutableListOf<String>()
                if(b.cash > 0.5) modes.add("Cash " + inr(b.cash))
                if(b.upi > 0.5) modes.add("UPI " + inr(b.upi))
                if(b.card > 0.5) modes.add("Card " + inr(b.card))
                if(b.finance.isNotBlank()) modes.add("Finance " + b.finance)
                Text((if(modes.isEmpty()) "No payment recorded" else modes.joinToString("  \u00b7  ")) +
                     (if(b.balance > 0.5) "   DUE \u20b9" + inr(b.balance) else ""),
                    fontSize = 10.sp, color = if(b.balance > 0.5) Color.Red else Color(0xFF2E7D32), maxLines = 2)
            }
            Divider(color = Color(0x14000000))
        }
        Spacer(Modifier.height(10.dp))
        Row {
            Button(onClick = { askPin = true }, modifier = Modifier.weight(1f)) { Text("EDIT NAME", fontSize = 11.sp) }
            Spacer(Modifier.width(5.dp))
            OutlinedButton(onClick = {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + phone)))
                } catch(e: Exception) { Toast.makeText(ctx, "No dialler", Toast.LENGTH_SHORT).show() }
            }, modifier = Modifier.weight(0.6f)) { Text("CALL", fontSize = 11.sp) }
            Spacer(Modifier.width(5.dp))
            OutlinedButton(onClick = {
                try {
                    val msg = "Hello " + (r?.name ?: "") + ","
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/91" + phone + "?text=" + android.net.Uri.encode(msg))))
                } catch(e: Exception) { Toast.makeText(ctx, "WhatsApp not found", Toast.LENGTH_SHORT).show() }
            }, modifier = Modifier.weight(1f)) { Text("WHATSAPP", fontSize = 11.sp) }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
fun LoginScreen(prefs: android.content.SharedPreferences, unlock: () -> Unit) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("LOCKED", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(value=input, onValueChange={input=it; error=""}, visualTransformation=PasswordVisualTransformation(),
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword, imeAction=ImeAction.Done),
            keyboardActions=KeyboardActions(onDone={ if(pinMatches(prefs, input)) unlock() else error = "Wrong PIN" }),
            label={Text("PIN")}, modifier=Modifier.fillMaxWidth().padding(24.dp))
        if(error.isNotBlank()) Text(error, color = Color.Red, fontSize = 14.sp)
        Button(onClick={ if(pinMatches(prefs, input)) unlock() else error = "Wrong PIN" }, modifier=Modifier.padding(8.dp)) { Text("UNLOCK") }
        val activity = ctx as? FragmentActivity
        if(activity != null && biometricReady(ctx)) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { askBiometric(activity, { unlock() }, { }) }) { Text("USE FINGERPRINT") }
        }
    }
}

@Composable
fun InvoiceScreen(isQuote: Boolean) {
    val focusManager = LocalFocusManager.current
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", android.content.Context.MODE_PRIVATE) }
    var offReload by remember { mutableStateOf(0) }
    val sellerState = prefs.getString("sState", "21") ?: "21"
    // rememberSaveable kept the first number for the life of the screen, so a new invoice code in
    // Settings never reached it. Keying it on the code makes the number follow the setting.
    val invKey = remember {
        val bl = loadBranches(ctx)
        val bb = bl.firstOrNull { it.code == activeBranchCode(prefs) } ?: bl.firstOrNull()
        (bb?.invCode ?: "") + "|" + (bb?.serialMonth ?: "") + "|" + (bb?.code ?: "")
    }
    var invNo by rememberSaveable(invKey) { mutableStateOf(nextInvoiceNo(ctx, prefs)) }
    // a day past 900 bills is worth saying out loud, but it must never stop a sale
    val invSerial = remember(invKey) { currentSerialToday(ctx, prefs) }
    val invNearFull = invSerial >= 900
    var date by rememberSaveable { mutableStateOf(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date())) }
    var payMode by rememberSaveable { mutableStateOf("") }; var delNote by rememberSaveable { mutableStateOf("") }
    var bName by rememberSaveable { mutableStateOf("") }
    var bAddr1 by rememberSaveable { mutableStateOf("") }; var bAddr2 by rememberSaveable { mutableStateOf("") }
    var bLandmark by rememberSaveable { mutableStateOf("") }; var bPincode by rememberSaveable { mutableStateOf("") }
    var bPhone by rememberSaveable { mutableStateOf("") }
    // Rule 159: above two lakh the buyer's PAN, or a Form 97 where they have none
    var bPan by rememberSaveable { mutableStateOf("") }
    var form97 by rememberSaveable { mutableStateOf(false) }
    var nameLocked by rememberSaveable { mutableStateOf(false) }
    // a customer who moved: only the address fields open, and only on request
    var addrUnlock by remember { mutableStateOf(false) }
    var addrSnapshot by remember { mutableStateOf(listOf("", "", "", "")) }
    var createdFor by remember { mutableStateOf("") }
    var custQuery by rememberSaveable { mutableStateOf("") }
    var custResults by remember { mutableStateOf(listOf<BuyerInfo>()) }
    var bGst by rememberSaveable { mutableStateOf("") }; var bState by rememberSaveable { mutableStateOf("") }
    var iDesc by rememberSaveable { mutableStateOf("") }; var iSerial by rememberSaveable { mutableStateOf("") }
    var iPrices by remember { mutableStateOf(emptyList<Pair<String, Double>>()) }
    var iHsn by rememberSaveable { mutableStateOf("") }; var iQty by rememberSaveable { mutableStateOf("1") }
    var iRate by rememberSaveable { mutableStateOf("") }; var iUnit by rememberSaveable { mutableStateOf("pcs") }
    var iTax by rememberSaveable { mutableStateOf(prefs.getString("defTax", "18") ?: "18") }
    var iDisc by rememberSaveable { mutableStateOf("0") }
    var items by rememberSaveable(stateSaver = InvItemListSaver) { mutableStateOf(listOf<InvItem>()) }
    var billDisc by rememberSaveable { mutableStateOf("") }; var exchange by rememberSaveable { mutableStateOf("") }
    // a phone taken in trade needs a purchase document, or the margin claim does not hold up
    var showTradeIn by remember { mutableStateOf(false) }
    var tiImei by remember { mutableStateOf("") }
    var tiModel by remember { mutableStateOf("") }
    var tiSeller by remember { mutableStateOf("") }
    var tiPhone by remember { mutableStateOf("") }
    var tiCond by remember { mutableStateOf("Used") }
    var tiDecl by remember { mutableStateOf(false) }
    var tiMsg by remember { mutableStateOf("") }
    var cash by rememberSaveable { mutableStateOf("") }; var upi by rememberSaveable { mutableStateOf("") }
    var card by rememberSaveable { mutableStateOf("") }; var finance by rememberSaveable { mutableStateOf("") }
    // finance, and the two things a payment can leave behind
    var finOn by rememberSaveable { mutableStateOf(false) }
    var finLender by rememberSaveable { mutableStateOf("") }
    var finTenure by rememberSaveable { mutableStateOf("6") }
    var finLoanId by rememberSaveable { mutableStateOf("") }
    var finDisb by rememberSaveable { mutableStateOf("") }
    var finEmi by rememberSaveable { mutableStateOf("") }
    var cardType by rememberSaveable { mutableStateOf("Credit") }
    var advAction by rememberSaveable { mutableStateOf("KEEP") }
    val (stockList, _) = loadState(emptyList<StockEntry>(), ctx) { withContext(Dispatchers.IO) { loadStock(ctx) } }
    var showStock by rememberSaveable { mutableStateOf(false) }
    var pickQuery by rememberSaveable { mutableStateOf("") }
    var pickOpen by remember { mutableStateOf(setOf<String>()) }
    // one row per handset: a stock line holding 3 IMEIs offers 3 choices
    val stockUnits: List<Pair<StockEntry, String>> = stockList.filter { it.qty > 0 }.flatMap { e ->
        val ims = e.imeiList()
        if(ims.isEmpty()) listOf(e to "") else ims.map { e to it }
    }
    val (customers, _) = loadState(emptyList<BuyerInfo>(), ctx) { withContext(Dispatchers.IO) { loadCustomers(ctx) } }
    var iBrand by rememberSaveable { mutableStateOf("") }
    var iCls by rememberSaveable { mutableStateOf("") }
    fun applyStockByImei(imeiNo: String) {
        val e = findStockByImei(stockList, imeiNo) ?: return
        iBrand = e.brand; iCls = e.cls
        // the merged field shows what was scanned, variant included
        iDesc = e.model + (if(e.variant.isBlank()) "" else " " + e.variant)
        iHsn = e.hsn
        if(e.mrp > 0.0) iRate = if(e.mrp == e.mrp.toLong().toDouble()) e.mrp.toLong().toString() else e.mrp.toString()
        iQty = "1"
        iPrices = skuPricesFor(ctx, e.model, e.variant)
        Toast.makeText(ctx, "Filled from stock: " + e.model, Toast.LENGTH_SHORT).show()
    }
    fun applyCustomerByPhone(phoneNo: String) {
        val c = findCustomerByPhone(customers, phoneNo) ?: return
        bName = c.name; bAddr1 = c.addr1; bAddr2 = c.addr2; bLandmark = c.landmark
        bPincode = c.pincode; bGst = c.gst; bState = c.state
        Toast.makeText(ctx, "Customer details filled: " + c.name, Toast.LENGTH_SHORT).show()
    }
    var scanOpen by remember { mutableStateOf(false) }
    fun startImeiScan() { scanOpen = true }
    if(scanOpen) BarcodeScannerDialog(
        onValue = { v -> iSerial = v; iDesc = v; applyStockByImei(v); scanOpen = false },
        onClose = { scanOpen = false })
    var showCustomers by rememberSaveable { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    fun clearBill() {
        invNo = nextInvoiceNo(ctx, prefs)
        bName=""; bAddr1=""; bAddr2=""; bLandmark=""; bPincode=""; bPhone=""; bGst=""; bState=""
        items = emptyList()
        billDisc=""; exchange=""; cash=""; upi=""; card=""; finance=""
        payMode=""; delNote=""
        finOn = false; finLender = ""; finTenure = "6"; finLoanId = ""; finDisb = ""; finEmi = ""
        cardType = "Credit"; advAction = "KEEP"
    }

    // Pay Mode follows the Cash / UPI / Card amounts, so it never contradicts them.
    val autoPayMode = listOf(
        if((cash.toDoubleOrNull() ?: 0.0) > 0.0) "CASH" else "",
        if((upi.toDoubleOrNull() ?: 0.0) > 0.0) "UPI" else "",
        if((card.toDoubleOrNull() ?: 0.0) > 0.0) "CARD" else ""
    ).filter{it.isNotBlank()}.joinToString(", ")
    LaunchedEffect(autoPayMode) { if(autoPayMode.isNotBlank() && payMode != autoPayMode) payMode = autoPayMode }

    // Rule 46: the place of supply decides the tax. It follows the delivery address, so a buyer
    // registered in Odisha who takes delivery in Bengal is inter-state.
    val posState = placeOfSupplyOf(bState, sellerState)
    // Section 186: what this customer has already paid in cash today, plus this bill
    val cashGuard by produceState(initialValue = null as CashGuard?, bPhone, cash) {
        value = withContext(Dispatchers.IO) {
            if(bPhone.trim().length >= 6) cashGuardFor(ctx, bPhone, cash.toDoubleOrNull() ?: 0.0) else null
        }
    }
    val calcBase = computeBill(items, billDisc.toDoubleOrNull() ?: 0.0, exchange.toDoubleOrNull() ?: 0.0,
        cash.toDoubleOrNull() ?: 0.0, upi.toDoubleOrNull() ?: 0.0, card.toDoubleOrNull() ?: 0.0, sellerState, posState, discountDivisor(prefs))
    // when the bill is financed, the unpaid part belongs to the lender, not to the customer
    val disbAmt = if(finOn) (finDisb.toDoubleOrNull() ?: 0.0) else 0.0
    val financedAmt = disbAmt
    val calc = if(finOn) computeBill(items, billDisc.toDoubleOrNull() ?: 0.0, exchange.toDoubleOrNull() ?: 0.0,
        cash.toDoubleOrNull() ?: 0.0, upi.toDoubleOrNull() ?: 0.0, card.toDoubleOrNull() ?: 0.0, sellerState, posState,
        discountDivisor(prefs), financedAmt) else calcBase

    if(showTradeIn) AlertDialog(
        onDismissRequest = { showTradeIn = false },
        title = { Text("Record the phone taken in trade") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 440.dp)) {
            Text("This is the purchase document. Without it the margin claim has nothing behind it.",
                fontSize = 11.sp, color = Color.Gray)
            OutlinedTextField(tiImei, { tiImei = it.filter { ch -> ch.isDigit() }.take(15) }, label={Text("IMEI of the old phone")},
                modifier=Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(tiModel, { tiModel = it }, label={Text("Model")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(tiSeller, { tiSeller = it }, label={Text("Who sold it to you - name")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(tiPhone, { tiPhone = it.filter { ch -> ch.isDigit() }.take(10) }, label={Text("Their phone")},
                modifier=Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Text("Condition", fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                listOf("Used", "Working", "Faulty", "Dead").forEach { cnd ->
                    val on = tiCond == cnd
                    OutlinedButton(onClick = { tiCond = cnd }, modifier = Modifier.padding(end = 5.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(cnd, fontSize = 11.sp, color = if(on) Color.White else Color.Black)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = tiDecl, onCheckedChange = { tiDecl = it })
                Text("The seller has signed a declaration that the phone is theirs to sell", fontSize = 11.sp)
            }
            val buy = exchange.toDoubleOrNull() ?: 0.0
            Text("Bought for \u20b9" + inr(buy) + ". Tax falls on the margin alone when you resell it, and only if the margin is positive.",
                fontSize = 10.sp, color = Color(0xFF465046), modifier = Modifier.padding(top = 6.dp))
        } },
        confirmButton = { TextButton(onClick = {
            if(tiImei.length < 15 || tiModel.isBlank() || tiSeller.isBlank()) {
                Toast.makeText(ctx, "The IMEI, the model and who sold it are needed", Toast.LENGTH_LONG).show()
            } else {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        saveTradeIn(ctx, TradeIn(0, tiImei, tiModel, exchange.toDoubleOrNull() ?: 0.0,
                            tiSeller, tiPhone, tiCond, tiDecl, System.currentTimeMillis(), 0, 0.0))
                    }
                    tiMsg = "Trade-in recorded and stocked as second-hand: " + tiModel + " for \u20b9" + inr(exchange.toDoubleOrNull() ?: 0.0)
                    showTradeIn = false
                }
            }
        }) { Text("SAVE") } },
        dismissButton = { TextButton(onClick = { showTradeIn = false }) { Text("CANCEL") } })

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(if(isQuote) "QUOTATION" else "TAX INVOICE", fontSize = 24.sp, fontWeight = FontWeight.Bold, color=Color.Blue)
            TextButton(onClick = { clearBill(); Toast.makeText(ctx, "Cleared", Toast.LENGTH_SHORT).show() }) { Text("RESET", color = Color.Red) }
        }
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            OutlinedTextField(invNo, {invNo=it}, label={Text("Inv No")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            if(invNearFull) Text("\u26a0 " + invSerial + " bills issued today. The number stays sixteen characters - past 999 the serial becomes A01 rather than a fourth digit.",
                fontSize = 11.sp, color = Color(0xFFB26A00))
            OutlinedTextField(date, {date=it}, label={Text("Date")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Row { OutlinedTextField(payMode, {payMode=it}, label={Text("Pay Mode")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(delNote, {delNote=it}, label={Text("Delivery Note")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            Text(if(autoPayMode.isBlank()) "Pay Mode fills itself from Cash / UPI / Card below" else "Pay Mode: $autoPayMode", fontSize=12.sp, color=Color(0xFF2E7D32))
            val cg = cashGuard
            if(cg != null && cg.level > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    if(cg.level == 2) "\u26a0 Cash today from this customer reaches \u20b9" + inr(cg.total) +
                        ". Section 186 bars two lakh or more in cash for one person in a day, one transaction or one event - the penalty is that amount again. Take the rest by UPI, card or bank."
                    else "\u26a0 Cash today from this customer is \u20b9" + inr(cg.total) +
                        ", close to the two lakh limit in Section 186. Anything above that in cash is barred.",
                    fontSize = 11.sp, color = if(cg.level == 2) Color.Red else Color(0xFFB26A00))
                Text("This is a warning. The bill can still be saved - but say it out loud to the customer first.",
                    fontSize = 10.sp, color = Color.Gray)
            }
        }}
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Customers (" + customerCount(ctx) + ")", fontWeight = FontWeight.Bold)
                TextButton(onClick = { showCustomers = !showCustomers }) { Text(if(showCustomers) "HIDE" else "SEARCH") }
            }
            // a customer who moved is a customer-record change, so it lives with the customer,
            // not with the buyer form
            if(nameLocked && !addrUnlock) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Moved house? " + bName.ifBlank { "This customer" }, fontSize = 11.sp, color = Color(0xFFB26A00))
                TextButton(onClick = {
                    addrSnapshot = listOf(bAddr1, bAddr2, bLandmark, bPincode)
                    addrUnlock = true
                }) { Text("UPDATE ADDRESS", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
            if(showCustomers) {
                OutlinedTextField(custQuery, { custQuery = it; custResults = searchCustomers(ctx, it, 20) },
                    label={Text("Name, phone or GSTIN")}, modifier=Modifier.fillMaxWidth(),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                    keyboardActions=KeyboardActions(onSearch={ custResults = searchCustomers(ctx, custQuery, 20) }))
                Text(if(custQuery.length < 2) "Type at least 2 characters - searches the whole customer list" else "${custResults.size} shown", fontSize = 11.sp, color = Color.Gray)
            }
            if(showCustomers) custResults.forEach { c ->
                Column(Modifier.fillMaxWidth().clickable {
                    bName = c.name; bAddr1 = c.addr1; bAddr2 = c.addr2; bLandmark = c.landmark
                    bPincode = c.pincode; bPhone = c.phone; bGst = c.gst; bState = c.state
                    nameLocked = true
                    showCustomers = false
                    Toast.makeText(ctx, "Filled from the customer record", Toast.LENGTH_SHORT).show()
                }.padding(vertical = 6.dp)) {
                    Text(c.name, fontWeight = FontWeight.Bold, maxLines = 2)
                    if(c.phone.isNotBlank()) Text("Ph: ${c.phone}" + (if(c.gst.isBlank()) "" else "  \u00b7  GSTIN: ${c.gst}"), fontSize = 12.sp)
                    val addr = listOf(c.addr1, c.addr2, c.pincode).filter { it.isNotBlank() }.joinToString(", ")
                    if(addr.isNotBlank()) Text(addr, fontSize = 12.sp, maxLines = 2)
                }
                Divider()
            }
        }}
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Buyer Details", fontWeight=FontWeight.Bold)
            if(nameLocked) Text("Existing customer - name, phone and GSTIN are locked", fontSize = 11.sp, color = Color(0xFF2E7D32))
            if(addrUnlock) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Change the address, then save it to the record.", fontSize = 11.sp, color = Color(0xFFB26A00))
                Row {
                    TextButton(onClick = {
                        bAddr1 = addrSnapshot.getOrElse(0) { "" }; bAddr2 = addrSnapshot.getOrElse(1) { "" }
                        bLandmark = addrSnapshot.getOrElse(2) { "" }; bPincode = addrSnapshot.getOrElse(3) { "" }
                        addrUnlock = false
                    }) { Text("CANCEL", fontSize = 11.sp) }
                    TextButton(onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                try {
                                    db(ctx).writableDatabase.execSQL(
                                        "UPDATE customers SET addr1=?, addr2=?, lmk=?, pin=? WHERE phone=?",
                                        arrayOf(bAddr1, bAddr2, bLandmark, bPincode, bPhone.trim()))
                                    true
                                } catch(e: Exception) { false }
                            }
                            addrUnlock = false
                            Toast.makeText(ctx, if(ok) "Address updated. Previous bills keep the address they were printed with." else "Could not update the address",
                                Toast.LENGTH_LONG).show()
                        }
                    }) { Text("SAVE NEW ADDRESS", fontSize = 11.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold) }
                }
            }
            val addrReadOnly = nameLocked && !addrUnlock
            OutlinedTextField(bName, {if(!nameLocked) bName=it}, readOnly = nameLocked, label={Text("Name")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(bAddr1, {if(!addrReadOnly) bAddr1=it}, readOnly = addrReadOnly, label={Text("Address Line 1")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(bAddr2, {if(!addrReadOnly) bAddr2=it}, readOnly = addrReadOnly, label={Text("Address Line 2")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(bLandmark, {if(!addrReadOnly) bLandmark=it}, readOnly = addrReadOnly, label={Text("Landmark")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(bPincode, {if(!addrReadOnly) bPincode=it}, readOnly = addrReadOnly, label={Text("Pincode")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }), modifier=Modifier.fillMaxWidth())
            OutlinedTextField(bPhone, {
                bPhone = it
                applyCustomerByPhone(it)
                if(it.trim().length >= 10) {
                    val known = findCustomerByPhone(ctx, it)
                    if(known != null) {
                        bName = known.name; bAddr1 = known.addr1; bAddr2 = known.addr2; bLandmark = known.landmark
                        bPincode = known.pincode; bGst = known.gst; bState = known.state
                        nameLocked = true
                        Toast.makeText(ctx, "Number registered to " + known.name, Toast.LENGTH_SHORT).show()
                    } else {
                        nameLocked = false
                        // the record exists from now on, and the bill completes it
                        if(it.trim().length >= 10 && createdFor != it.trim()) {
                            createdFor = it.trim()
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    upsertCustomer(ctx, BuyerInfo(bName.trim(), bAddr1, bAddr2, bLandmark,
                                        bPincode, it.trim(), bGst, bState), System.currentTimeMillis())
                                }
                            }
                        }
                    }
                }
            }, label={Text("Phone")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone, imeAction=ImeAction.Next), modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Row { OutlinedTextField(bGst, {if(!nameLocked) bGst=it}, readOnly = nameLocked, label={Text("GSTIN")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(bState, {if(!nameLocked) bState=it}, readOnly = nameLocked, label={Text("State Code")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            // Rule 159: above two lakh the PAN is a particular the invoice cannot be short of
            OutlinedTextField(bPan, { v -> bPan = v.uppercase().filter { it.isLetterOrDigit() }.take(10) },
                label={Text("Buyer PAN (above \u20b92 lakh)")}, modifier=Modifier.fillMaxWidth(), singleLine = true,
                supportingText = { Text("AAAAA9999A", fontSize = 9.sp) })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = form97, onCheckedChange = { form97 = it })
                Text("Buyer has no PAN - Form 97 declaration taken", fontSize = 11.sp)
            }
            val gate = billGateProblems(calc.taxable, calc.grand, bName, bAddr1, bState, bGst, bPan, form97)
            if(gate.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(top = 4.dp)) { Column(Modifier.padding(10.dp)) {
                    Text("This bill cannot be saved yet", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Red)
                    gate.forEach { Text("\u2022 " + it, fontSize = 11.sp, color = Color.Red) }
                } }
            }
            // say where the supply is deemed to be made, and what that brings
            Text("Place of supply: " + posState + " - " + stateName(posState) +
                 (if(calc.interState) "  \u00b7  other state, so IGST" else "  \u00b7  same state, so CGST + SGST"),
                fontSize=12.sp, color= if(calc.interState) Color(0xFFB26A00) else Color(0xFF2E7D32))
        }}
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("From Stock (${stockUnits.size})", fontWeight = FontWeight.Bold)
                TextButton(onClick = { showStock = !showStock }) { Text(if(showStock) "HIDE" else "PICK") }
            }
            if(stockUnits.isEmpty()) Text("No stock yet - add it in the Stock tab", fontSize = 12.sp)
            if(showStock) {
                // a thousand models cannot be a wall: ask for one, then show only its units
                OutlinedTextField(pickQuery, { pickQuery = it }, label = { Text("Type model, variant, SKU or IMEI") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                val q = pickQuery.trim()
                val shown = stockUnits.filter { pair ->
                    q.isEmpty() || pair.first.model.contains(q, true) || pair.first.variant.contains(q, true) ||
                    pair.first.brand.contains(q, true) || pair.second.contains(q, true)
                }
                val byGroup = shown.groupBy { pair ->
                    pair.first.model.trim().uppercase() + "|" + pair.first.variant.trim().uppercase()
                }.toList().sortedBy { it.first.lowercase() }
                if(q.isEmpty()) Text("Type to find a model - " + byGroup.size + " model(s) in stock", fontSize = 11.sp, color = Color.Gray)
                else if(byGroup.isEmpty()) Text("Nothing in stock matches \"" + q + "\"", fontSize = 12.sp, color = Color(0xFFB26A00))
                byGroup.take(if(q.isEmpty()) 12 else 40).forEach { group ->
                    val items = group.second
                    val first = items.first().first
                    val key = group.first
                    val open = pickOpen.contains(key)
                    Row(Modifier.fillMaxWidth().clickable { pickOpen = if(open) pickOpen - key else pickOpen + key }
                        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(first.model + (if(first.variant.isBlank()) "" else "  \u00b7  " + first.variant), fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(items.size.toString() + (if(items.size == 1) " in stock" else " in stock") +
                                 (if(first.mrp > 0.0) "  \u00b7  MRP \u20b9" + inr(first.mrp) else "  \u00b7  MRP not set") +
                                 (if(first.supplier.isBlank()) "" else "  \u00b7  " + first.supplier), fontSize = 12.sp, color = Color.Gray, maxLines = 2)
                        }
                        Text(if(open) "\u25b2" else "\u25bc", fontSize = 12.sp, color = Color.Gray)
                    }
                    if(open) items.forEach { pair ->
                        val entry = pair.first; val imeiNo = pair.second
                        Row(Modifier.fillMaxWidth().clickable {
                            iBrand = entry.brand; iCls = entry.cls
                            iDesc = entry.model + (if(entry.variant.isBlank()) "" else " " + entry.variant)
                            iSerial = imeiNo
                            iHsn = entry.hsn
                            if(entry.mrp > 0.0) iRate = if(entry.mrp == entry.mrp.toLong().toDouble()) entry.mrp.toLong().toString() else entry.mrp.toString()
                            iQty = "1"
                            showStock = false
                            Toast.makeText(ctx, "Filled from stock", Toast.LENGTH_SHORT).show()
                        }.padding(start = 12.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if(imeiNo.isBlank()) "no serial" else imeiNo, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2)
                            Text("ADD", fontSize = 11.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                        }
                    }
                    Divider()
                }
            }
        }}
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Add Item", fontWeight=FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AutoSuggestField("Model, variant or IMEI", iDesc, { v ->
                    iDesc = v
                    // a serial typed or pasted brings the whole line with it
                    if(v.trim().length >= 10 && v.trim().all { it.isDigit() }) applyStockByImei(v)
                }, (stockUnits.map { it.first.model + (if(it.first.variant.isBlank()) "" else "  \u00b7  " + it.first.variant) }.distinct() +
                    stockUnits.map { it.second }.filter { it.isNotBlank() }).take(300),
                    { picked ->
                        val hit = stockUnits.firstOrNull { it.second == picked }
                        if(hit != null) {
                            val e = hit.first
                            iBrand = e.brand; iCls = e.cls
                            iDesc = e.model + (if(e.variant.isBlank()) "" else " " + e.variant)
                            iSerial = hit.second; iHsn = e.hsn
                            if(e.mrp > 0.0) iRate = if(e.mrp == e.mrp.toLong().toDouble()) e.mrp.toLong().toString() else e.mrp.toString()
                            iQty = "1"
                            iPrices = skuPricesFor(ctx, e.model, e.variant)
                        } else iDesc = picked
                    }, Modifier.weight(1f), allowNew = true)
                IconButton(onClick = { startImeiScan() }) { Icon(Icons.Default.QrCodeScanner, "Scan IMEI") }
            }
            // a price list carries a landing price per way of paying; show them, apply on tap
            if(iPrices.any { it.second > 0.5 }) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp)) {
                    iPrices.filter { it.second > 0.5 }.forEach { (label, price) ->
                        val on = Math.abs((iRate.toDoubleOrNull() ?: 0.0) - price) < 0.5
                        OutlinedButton(onClick = {
                            iRate = if(price == price.toLong().toDouble()) price.toLong().toString() else price.toString()
                        }, modifier = Modifier.padding(end = 5.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 1.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                            Text(label + " \u20b9" + inr(price), fontSize = 10.sp, color = if(on) Color.White else Color.Black)
                        }
                    }
                }
            }
            if(iSerial.isNotBlank()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Serial: " + iSerial, fontSize = 12.sp, color = Color(0xFF2E7D32), modifier = Modifier.weight(1f), maxLines = 2)
                TextButton(onClick = { iSerial = "" }) { Text("CLEAR", fontSize = 11.sp) }
            }
            Row { OutlinedTextField(iHsn, {iHsn=it}, label={Text("HSN")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(iUnit, {iUnit=it}, label={Text("Unit")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            Row { OutlinedTextField(iQty, {iQty=it}, label={Text("Qty")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(iRate, {iRate=it}, label={Text("Rate (Inc. Tax)")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            Row(Modifier.padding(top=5.dp)) { OutlinedTextField(iTax, {iTax=it}, label={Text("GST %")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(iDisc, {iDisc=it}, label={Text("Disc %")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            Button(onClick={
                if(iDesc.isNotEmpty()) {
                    // the rate follows the HSN's history where one exists; the typed rate is the
                    // fallback, which is what an old product without an HSN will use
                    val typedRate = (iTax.toDoubleOrNull() ?: 18.0).coerceIn(0.0, 100.0)
                    val lineRate = rateOn(ctx, iHsn, System.currentTimeMillis(), typedRate)
                    // if this serial came in as a trade-in, tax falls on the margin alone
                    val lineMarginCost = tradeInBuyback(ctx, iSerial)
                    items = items + InvItem(iDesc, iSerial, iHsn, iQty.toDoubleOrNull() ?: 1.0, iRate.toDoubleOrNull() ?: 0.0, iUnit,
                        lineRate, (iDisc.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0),
                        iBrand, iCls, lineMarginCost)
                    iDesc=""; iSerial=""; iQty="1"; iRate=""; iDisc="0"; iBrand=""; iCls=""
                }
            }, modifier=Modifier.fillMaxWidth().padding(top=5.dp)) { Text("ADD") }
        }}
        items.forEachIndexed{ idx, it ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${idx+1}. ${it.desc} (${qtyText(it.qty)} ${it.unit}) \u20b9${fmt(it.rate)}" + (if(it.discount>0.004) " -${fmt(it.discount)}%" else ""), Modifier.weight(1f))
                IconButton(onClick={ val m=items.toMutableList(); m.removeAt(idx); items=m }) { Icon(Icons.Default.Delete,"Del",tint=Color.Red) }
            }
            Divider()
        }
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Charges", fontWeight=FontWeight.Bold)
            Row { OutlinedTextField(billDisc, {billDisc=it}, label={Text("Bill Discount \u20b9")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(exchange, {exchange=it}, label={Text("Exchange \u20b9")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            // Section 24 of the CGST Rules: tax on the margin alone, and only on a positive one
            if((exchange.toDoubleOrNull() ?: 0.0) > 0.0) {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Exchange \u20b9" + inr(exchange.toDoubleOrNull() ?: 0.0), fontSize = 11.sp, color = Color(0xFF465046),
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { showTradeIn = true },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("RECORD TRADE-IN", fontSize = 11.sp, color = Color(0xFF2E7D32))
                    }
                }
                if(tiMsg.isNotBlank()) Text(tiMsg, fontSize = 10.sp, color = Color(0xFF2E7D32))
                Text("The phone enters stock as second-hand and margin-eligible. Without a purchase document - IMEI, buyback, seller and a signed declaration - the claim will not hold up at assessment.",
                    fontSize = 9.sp, color = Color(0xFFB26A00))
            }
            Text("Payment", fontWeight=FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Row { OutlinedTextField(cash, {cash=it}, label={Text("Cash \u20b9")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(upi, {upi=it}, label={Text("UPI \u20b9")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(card, {card=it}, label={Text("Card \u20b9")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.weight(1f), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { cardType = if(cardType == "Credit") "Debit" else "Credit" },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Text("Card: " + cardType, fontSize = 11.sp)
                }
                Spacer(Modifier.width(8.dp))
                Text("Kept for the MDR on your settlement.", fontSize = 10.sp, color = Color.Gray)
            }
            // what is left after everything that came in
            val balNow = calc.grand - calc.paid - financedAmt
            Divider(Modifier.padding(vertical = 4.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(if(balNow > 0.5) "Balance - udhaar" else if(balNow < -0.5) "Balance - advance" else "Balance",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("\u20b9" + inr(Math.abs(balNow)), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = if(balNow > 0.5) Color.Red else if(balNow < -0.5) Color(0xFFB26A00) else Color(0xFF2E7D32))
            }
            if(balNow > 0.5 && finOn) Text(
                "A finance bill cannot leave a balance: the customer is already borrowing from the lender. Raise the down payment or the loan will be rejected.",
                fontSize = 11.sp, color = Color.Red)
            if(balNow < -0.5) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { advAction = "KEEP" }, modifier = Modifier.padding(end = 5.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(advAction == "KEEP") Color(0xFF2E7D32) else Color.Transparent)) {
                    Text("KEEP AS ADVANCE", fontSize = 10.sp, color = if(advAction == "KEEP") Color.White else Color.Black)
                }
                OutlinedButton(onClick = { advAction = "REFUND" },
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(advAction == "REFUND") Color(0xFF2E7D32) else Color.Transparent)) {
                    Text("REFUND", fontSize = 10.sp, color = if(advAction == "REFUND") Color.White else Color.Black)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = finOn, onCheckedChange = { finOn = it })
                Text("Paid by finance (EMI)", fontSize = 13.sp)
            }
            if(finOn) Column(Modifier.fillMaxWidth()) {
                PickerField("Lender", finLender, INDIAN_LENDERS, { finLender = it }, Modifier.fillMaxWidth(), allowNew = true)
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(finTenure, { finTenure = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text("Tenure (months)") }, modifier = Modifier.weight(1f), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(5.dp))
                    OutlinedTextField(finLoanId, { finLoanId = it }, label = { Text("Loan / App ID") },
                        modifier = Modifier.weight(1.6f), singleLine = true)
                }
                // the Delivery Order states the disbursement: what the lender pays the shop.
                // the down payment is whatever the bill needs on top of it, and it is not typed.
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(finEmi, { finEmi = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Monthly EMI \u20b9") }, modifier = Modifier.weight(1f), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(5.dp))
                    Text("x " + (finTenure.ifBlank { "0" }) + " months = \u20b9" +
                         inr((finEmi.toDoubleOrNull() ?: 0.0) * (finTenure.toIntOrNull() ?: 0)),
                        fontSize = 11.sp, color = Color.Gray, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(finDisb, { finDisb = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Disbursement on the DO \u20b9") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                val disb = finDisb.toDoubleOrNull() ?: 0.0
                // paise round UP to the rupee: the shop never carries a fraction, and never loses one
                val dpNeeded = if(disb > 0.0) Math.ceil((calc.grand - disb).coerceAtLeast(0.0)) else 0.0
                if(disb > 0.0) {
                    Text("Down payment  \u20b9" + inr(dpNeeded) + "   (bill \u20b9" + inr(calc.grand) + " \u2212 disbursement \u20b9" + inr(disb) + ")",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                    val gap = calc.paid - dpNeeded
                    Text(
                        if(Math.abs(gap) < 0.005) "\u2713 collected \u20b9" + inr(calc.paid) + " - exact"
                        else if(gap < 0) "\u2717 short by \u20b9" + inr(-gap) + ". The down payment on this DO is \u20b9" + inr(dpNeeded) + "."
                        else "\u2717 over by \u20b9" + inr(gap) + ". The down payment on this DO is \u20b9" + inr(dpNeeded) + ".",
                        fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        color = if(Math.abs(gap) < 0.005) Color(0xFF2E7D32) else Color.Red)
                }
                Text("The lender pays the shop \u20b9" + inr(disb) + ". The EMI is between the customer and the lender.",
                    fontSize = 10.sp, color = Color.Gray)
            }
        }}
        Card(Modifier.padding(vertical=5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Summary", fontWeight=FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Gross Value"); Text("\u20b9${fmt(calc.gross)}") }
            val shownDiscount = calc.itemDiscount + calc.billDiscount
            if(shownDiscount>0.004) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Less Discount"); Text("-\u20b9${fmt(shownDiscount)}") }
            if(calc.marginBuyback > 0.004) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("Less buyback (not taxable)", fontSize = 12.sp, color = Color(0xFFB26A00))
                Text("\u20b9${fmt(calc.marginBuyback)}", color = Color(0xFFB26A00))
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Taxable Value"); Text("\u20b9${fmt(calc.taxable)}") }
            if(calc.interState) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("IGST"); Text("\u20b9${fmt(calc.igst)}") }
            else { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("CGST"); Text("\u20b9${fmt(calc.cgst)}") }; Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("SGST"); Text("\u20b9${fmt(calc.sgst)}") } }
            if(Math.abs(calc.roundOff)>=0.005) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Round Off"); Text("\u20b9${fmt(calc.roundOff)}") }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Grand Total", fontWeight=FontWeight.Bold, fontSize = 15.sp)
                Text("\u20b9${fmt(calc.grand)}", fontWeight=FontWeight.Bold, fontSize = 18.sp, color = Color(0xFF1B5E20))
            }
            if(calc.paid>0.004) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Paid"); Text("\u20b9${fmt(calc.paid)}") }
            if(Math.abs(calc.balance)>0.004) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Balance Due", color=Color.Red, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("\u20b9${fmt(calc.balance)}", color=Color.Red, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }}
        Spacer(Modifier.height(10.dp))
        Button(enabled = !busy, onClick={
            val sName = prefs.getString("sName", "") ?: ""
            if(sName.isEmpty()) Toast.makeText(ctx, "Setup Settings First!", Toast.LENGTH_SHORT).show()
            else if(items.isEmpty()) Toast.makeText(ctx, "Add at least one item", Toast.LENGTH_SHORT).show()
            else if(!isQuote && bPhone.trim().length < 10) Toast.makeText(ctx, "A phone number is needed to bill - every sale belongs to a customer", Toast.LENGTH_LONG).show()
            else if(finOn && finLender.isBlank()) Toast.makeText(ctx, "Choose the lender", Toast.LENGTH_SHORT).show()
            else if(finOn && disbAmt <= 0.5) Toast.makeText(ctx, "Enter the disbursement from the Delivery Order", Toast.LENGTH_LONG).show()
            else if(finOn && Math.abs(calc.paid - Math.ceil((calc.grand - disbAmt).coerceAtLeast(0.0))) >= 0.005) {
                val need = Math.ceil((calc.grand - disbAmt).coerceAtLeast(0.0))
                Toast.makeText(ctx, "Collect exactly \u20b9" + inr(need) + " down - not more, not less", Toast.LENGTH_LONG).show()
            }
            else {
                // Snapshot everything now: the form is cleared once the PDF is written.
                val snapInv = invNo; val snapDate = date
                // a bill with a lender or a balance must say so on the invoice
                val snapPay = listOf(payMode, if(finOn) "FINANCE" else "", if(calc.balance > 0.5) "UDHAAR" else "")
                    .filter { it.isNotBlank() }.distinct().joinToString(", ")
                val snapNote = delNote
                val snapItems = items; val snapCalc = calc
                val snapBuyer = listOf(bName, bAddr1, bAddr2, bLandmark, bPincode, bPhone, bGst, bState)
                // the two gates are not warnings: above these thresholds the invoice would be
                // short of a particular the law requires, so it does not get written
                val gateStop = billGateProblems(snapCalc.taxable, snapCalc.grand, bName, bAddr1, bState, bGst, bPan, form97)
                if(gateStop.isNotEmpty()) {
                    Toast.makeText(ctx, gateStop.first(), Toast.LENGTH_LONG).show()
                } else {
                val snapFinance = if(finOn) listOf("FINANCE", finLender.trim(), finTenure.ifBlank { "0" },
                    (finEmi.toDoubleOrNull() ?: 0.0).toString(), (finDisb.toDoubleOrNull() ?: 0.0).toString(),
                    finLoanId.trim()).joinToString("|") else finance
                val billMs = System.currentTimeMillis()
                // snapshot the outlet details with the bill, so a reprint later shows the
                // address that was in force when the bill was made
                val sel = SellerInfo(sName,
                    listOf(prefs.getString("sAddr1","")?:"", prefs.getString("sAddr2","")?:"").filter{it.isNotBlank()}.joinToString("\n"),
                    prefs.getString("sPhone","")?:"", prefs.getString("sEmail","")?:"", prefs.getString("sLandmark","")?:"",
                    prefs.getString("sPincode","")?:"", prefs.getString("sGst","")?:"", prefs.getString("sBank","")?:"",
                    prefs.getString("sIfsc","")?:"", prefs.getString("sJuris","")?:"", prefs.getString("sUpi","")?:"",
                    prefs.getString("sState","21")?:"21")
                val buyer = BuyerInfo(snapBuyer[0], snapBuyer[1], snapBuyer[2], snapBuyer[3], snapBuyer[4], snapBuyer[5], snapBuyer[6], snapBuyer[7])
                val snapBillDisc = billDisc.toDoubleOrNull() ?: 0.0; val snapExch = exchange.toDoubleOrNull() ?: 0.0
                val snapCash = cash.toDoubleOrNull() ?: 0.0; val snapUpi = upi.toDoubleOrNull() ?: 0.0; val snapCard = card.toDoubleOrNull() ?: 0.0
                busy = true
                scope.launch {
                    val file = try {
                        withContext(Dispatchers.IO) {
                            saveInvoiceData(ctx, billMs, isQuote, snapInv, snapDate, snapPay, snapNote, buyer, sel,
                                snapBillDisc, snapExch, snapCash, snapUpi, snapCard, snapFinance, snapCalc, snapItems)
                            recordPan(ctx, billMs, bPan, form97)
                            // no PDF is kept: this one goes to the cache only so it can be shown now
                            createPdf(ctx, isQuote, snapInv, snapDate, snapPay, snapNote, sel.name, sel.addr, sel.phone, sel.email,
                                sel.landmark, sel.pincode, sel.gst, sel.bank, sel.ifsc, sel.juris,
                                buyer.name, buyer.addr1, buyer.addr2, buyer.landmark, buyer.pincode, buyer.phone, buyer.gst, buyer.state,
                                snapItems, snapCalc, snapFinance, billMs, sel.upi, billOutDir(ctx))
                        }
                    } catch(e: Exception) {
                        null
                    }
                    busy = false
                    if(file == null) { Toast.makeText(ctx, "Could not write the PDF", Toast.LENGTH_LONG).show() }
                    else {
                        if(!isQuote) {
                            if(finOn && finLender.isNotBlank()) {
                                saveFinance(ctx, FinanceRec(billMs, snapInv, snapDate, buyer.name, buyer.phone,
                                    finLender.trim(), finTenure.toIntOrNull() ?: 0, finLoanId.trim(),
                                    snapCash, snapCard, snapUpi, financedAmt,
                                    0.0, "Cash", disbAmt, "PENDING", "",
                                    System.currentTimeMillis()))
                            }
                            bumpInvoiceNo(ctx, prefs); clearBill()
                            scope.launch { withContext(Dispatchers.IO) { deductStock(ctx, snapItems) } }
                        }
                        // the invoice is saved; sharing is done later from Files -> Bills
                        Toast.makeText(ctx, "Invoice saved - find it under Files \u2192 Bills", Toast.LENGTH_LONG).show()
                    }
                }
                }
            }
        }, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))) { Text(if(busy) "SAVING..." else if(isQuote) "SAVE QUOTATION" else "GENERATE INVOICE") }
        Spacer(Modifier.height(60.dp))
    }
}

// --- SECONDARY SCREENS ---
// The first load after a restore can land while the rebuild still holds the database. It threw,
// was swallowed, and the screen stayed empty for the rest of the session. One retry, then say so.
suspend fun <T> loadWithRetry(what: String, fallback: T, loader: suspend () -> T): T = try {
    loader()
} catch(e: Exception) {
    try {
        kotlinx.coroutines.delay(600)
        loader()
    } catch(e2: Exception) {
        noteLoadError(what, e2)
        fallback
    }
}

@Composable
fun LoadingRow(text: String) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 13.sp, color = Color.Gray)
    }
}
// Loads data off the main thread and says whether it is still working, so a screen can
// show a spinner instead of an empty list on a big data set.
@Composable
fun <T> loadState(initial: T, key1: Any?, key2: Any? = null, loader: suspend () -> T): Pair<T, Boolean> {
    val state = produceState(initial to true, key1, key2) {
        value = initial to true
        value = loader() to false
    }
    return state.value
}
@Composable fun LedgerScreen() {
    val focusManager = LocalFocusManager.current
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var p by rememberSaveable { mutableStateOf("") }; var t by rememberSaveable { mutableStateOf("DEBIT") }
    var a by rememberSaveable { mutableStateOf("") }; var d by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var openParty by remember { mutableStateOf<String?>(null) }
    var showAllParties by remember { mutableStateOf(false) }
    var showAllEntries by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf("accounts") }
    var page by rememberSaveable { mutableStateOf(0) }
    val (entries, loadingEntries) = loadState(emptyList<LedgerEntry>(), reload) { withContext(Dispatchers.IO) { loadLedger(ctx) } }
    val (invoices, loadingInvoices) = loadState(emptyList<InvoiceRec>(), reload) { withContext(Dispatchers.IO) { loadInvoices(ctx) } }
    val accounts = partyAccounts(entries, invoices)
    val outstanding = accounts.sumOf { it.net }
    val shown = entries.filter { filter.isBlank() || it.party.trim().equals(filter, true) }.reversed()
    if(openParty != null) {
        val who = openParty!!
        val mineBills = invoices.filter { it.buyer.trim().equals(who, true) }.sortedByDescending { it.whenMs }
        val mineEntries = entries.filter { it.party.trim().equals(who, true) }.reversed()
        val net = mineBills.sumOf { it.balance } + mineEntries.filter { it.type == "DEBIT" }.sumOf { it.amount } -
                  mineEntries.filter { it.type == "CREDIT" }.sumOf { it.amount }
        AlertDialog(
            onDismissRequest = { openParty = null },
            title = { Text(who) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Balance", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("\u20b9" + inr(net), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        color = if(net > 0.5) Color.Red else Color(0xFF2E7D32))
                }
                Spacer(Modifier.height(6.dp))
                if(mineBills.isEmpty() && mineEntries.isEmpty()) Text("Nothing recorded for this party yet.", fontSize = 12.sp, color = Color.Gray)
                if(mineBills.isNotEmpty()) {
                    Text("BILLS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                    mineBills.take(30).forEach { b ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(b.date + "  \u00b7  " + b.invNo, fontSize = 11.sp, maxLines = 1)
                                if(b.balance > 0.5) Text("due \u20b9" + inr(b.balance), fontSize = 10.sp, color = Color.Red)
                                else Text("paid", fontSize = 10.sp, color = Color(0xFF2E7D32))
                            }
                            Text("\u20b9" + inr(b.total), fontSize = 11.sp)
                        }
                    }
                }
                if(mineEntries.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("KHATA", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                    mineEntries.take(30).forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(e.date + "  \u00b7  " + e.desc.ifBlank { e.type }, fontSize = 11.sp, maxLines = 1)
                            }
                            Text((if(e.type == "DEBIT") "+" else "\u2212") + "\u20b9" + inr(e.amount), fontSize = 11.sp,
                                color = if(e.type == "DEBIT") Color.Red else Color(0xFF2E7D32))
                        }
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { filter = who; openParty = null }) { Text("FILTER LIST") } },
            dismissButton = { TextButton(onClick = { openParty = null }) { Text("CLOSE") } })
    }

    LazyColumn(Modifier.padding(16.dp)) {
        item {
        Text("LEDGER", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if(loadingEntries || loadingInvoices) LoadingRow("Reading ledger and bills...")
        Card(Modifier.padding(vertical = 10.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Outstanding", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("Total receivable")
                Text("\u20b9${fmt(outstanding)}", fontWeight = FontWeight.Bold, color = if(outstanding > 0.004) Color.Red else Color(0xFF2E7D32))
            }
            Text("Manual khata plus unpaid balances on bills", fontSize = 12.sp)
        }}
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            listOf("accounts" to "Accounts", "matrix" to "Matrix", "daybook" to "Day book").forEach { (id, label) ->
                val on = tab == id
                OutlinedButton(onClick = { tab = id; page = 0 }, modifier = Modifier.weight(1f).padding(end = 4.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                    Text(label, fontSize = 11.sp, maxLines = 1, color = if(on) Color.White else Color.Black)
                }
            }
        }
        }
        if(tab == "accounts") item {
            // who has owed longest, before who owes most
            val nowMs = System.currentTimeMillis()
            val dues = invoices.filter { it.balance > 0.5 }
            fun ageOf(ms: Long): Int = ((nowMs - ms) / 86400000L).toInt()
            val buckets = listOf(
                "0-30 days" to dues.filter { ageOf(it.whenMs) <= 30 }.sumOf { it.balance },
                "31-60 days" to dues.filter { ageOf(it.whenMs) in 31..60 }.sumOf { it.balance },
                "61-90 days" to dues.filter { ageOf(it.whenMs) in 61..90 }.sumOf { it.balance },
                "over 90 days" to dues.filter { ageOf(it.whenMs) > 90 }.sumOf { it.balance })
            if(dues.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(12.dp)) {
                Text("RECEIVABLE BY AGE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                buckets.forEach { (label, amt) ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(label, fontSize = 12.sp, color = Color.Gray)
                        Text("\u20b9" + inr(amt), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            color = if(label == "over 90 days" && amt > 0.5) Color.Red else Color(0xFF1A1A1A))
                    }
                }
            }}
        }
        if(tab == "accounts" && accounts.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("PARTIES", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                TextButton(onClick = { showAllParties = !showAllParties }) {
                    Text(if(showAllParties) "SHOW FEWER" else "SHOW ALL " + accounts.size, fontSize = 11.sp)
                }
            }
            Divider()
        }
        if(tab == "accounts" && accounts.isNotEmpty()) items(if(showAllParties) accounts else accounts.take(20), key = { it.party }) { acc ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { openParty = acc.party }) {
                    Text(acc.party, fontWeight = FontWeight.Bold, maxLines = 1, fontSize = 13.sp)
                    val age = partyAgeDays(entries, invoices, acc.party, System.currentTimeMillis())
                    Text("bills \u20b9" + fmt(acc.billDue) + "  \u00b7  khata \u20b9" + fmt(acc.manual) +
                         (if(acc.net > 0.004) "  \u00b7  " + age.toString() + "d" else ""),
                        fontSize = 11.sp,
                        color = if(age >= 60 && acc.net > 0.004) Color.Red else Color.Gray, maxLines = 1)
                }
                Text("\u20b9" + fmt(acc.net), color = if(acc.net > 0.004) Color.Red else Color(0xFF2E7D32),
                    fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if(acc.net > 0.004) IconButton(onClick = { shareReminder(ctx, acc.party, acc.net, prefs.getString("sName","")?:"") }) {
                    Icon(Icons.Default.Share, "Remind")
                }
            }
            Divider(color = Color(0x14000000))
        }
        item {
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Add Entry", fontWeight = FontWeight.Bold)
            OutlinedTextField(p, {p=it}, label={Text("Party")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Row {
                Button(onClick={t="DEBIT"}, colors=ButtonDefaults.buttonColors(containerColor=if(t=="DEBIT")Color.Red else Color.Gray), modifier=Modifier.weight(1f)){Text("OWES (DEBIT)")}
                Spacer(Modifier.width(5.dp))
                Button(onClick={t="CREDIT"}, colors=ButtonDefaults.buttonColors(containerColor=if(t=="CREDIT")Color.Green else Color.Gray), modifier=Modifier.weight(1f)){Text("PAID (CREDIT)")}
            }
            OutlinedTextField(a, {a=it}, label={Text("Amount")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(d, {d=it}, label={Text("Note")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Button(onClick={
                val amt = a.toDoubleOrNull() ?: 0.0
                if(p.isNotBlank() && amt > 0.0) {
                    val en = LedgerEntry(System.currentTimeMillis(), SimpleDateFormat("dd-MM", Locale.ENGLISH).format(Date()), p.trim(), t, amt, d.trim())
                    scope.launch {
                        withContext(Dispatchers.IO) { saveLedgerEntry(ctx, en) }
                        reload++; p=""; a=""; d=""
                    }
                }
            }, modifier=Modifier.fillMaxWidth()) { Text("ADD") }
        }}
        }
        if(tab == "matrix") item {
            val monthsBack = 8
            val cal = Calendar.getInstance()
            val cols = (0 until monthsBack).map { back ->
                val c = Calendar.getInstance().apply {
                    set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -(monthsBack - 1 - back))
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val end = Calendar.getInstance().apply { timeInMillis = c.timeInMillis; add(Calendar.MONTH, 1) }
                Triple(SimpleDateFormat("MMM", Locale.ENGLISH).format(Date(c.timeInMillis)), c.timeInMillis, end.timeInMillis)
            }
            val top = accounts.filter { it.net > 0.5 }.take(20)
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth()) {
                    Text("ACCOUNT", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(120.dp))
                    cols.forEach { (label, _, _) ->
                        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(62.dp))
                    }
                    Text("DUE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(70.dp))
                }
                Divider()
                top.forEach { acc ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(acc.party, fontSize = 11.sp, modifier = Modifier.width(120.dp).clickable { openParty = acc.party }, maxLines = 1)
                        cols.forEach { (_, from, to) ->
                            val v = invoices.filter { it.buyer.trim().equals(acc.party, true) && it.whenMs >= from && it.whenMs < to }
                                .sumOf { it.total }
                            Text(if(v <= 0.5) "\u2013" else inr(v), fontSize = 10.sp,
                                color = if(v <= 0.5) Color.Gray else Color(0xFF1A1A1A),
                                modifier = Modifier.width(62.dp).clickable { if(v > 0.5) openParty = acc.party })
                        }
                        Text(inr(acc.net), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if(acc.net > 0.5) Color.Red else Color(0xFF2E7D32),
                            modifier = Modifier.width(70.dp).clickable { openParty = acc.party })
                    }
                    Divider(color = Color(0x10000000))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("TOTAL", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(120.dp))
                    cols.forEach { (_, from, to) ->
                        Text(inr(invoices.filter { it.whenMs >= from && it.whenMs < to }.sumOf { it.total }),
                            fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(62.dp))
                    }
                    Text(inr(top.sumOf { it.net }), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(70.dp))
                }
            }
            Text("What each account bought, month by month. Swipe sideways for the full year.",
                fontSize = 10.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
        }

        if(tab == "daybook" && filter.isNotBlank()) item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Showing: $filter", fontWeight = FontWeight.Bold)
                TextButton(onClick = { filter = "" }) { Text("SHOW ALL") }
            }
        }
        if(tab == "daybook") {
            val pageSize = 25
            val pages = ((shown.size + pageSize - 1) / pageSize).coerceAtLeast(1)
            val safePage = page.coerceIn(0, pages - 1)
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("DAY BOOK  " + shown.size + " entries", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF465046))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { if(safePage > 0) page = safePage - 1 }, enabled = safePage > 0) { Text("\u2039", fontSize = 18.sp) }
                        Text((safePage + 1).toString() + " / " + pages, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { if(safePage < pages - 1) page = safePage + 1 }, enabled = safePage < pages - 1) { Text("\u203a", fontSize = 18.sp) }
                    }
                }
                Divider()
            }
            items(shown.drop(safePage * pageSize).take(pageSize), key = { it.id }) {
            Row(Modifier.padding(8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(it.party, fontWeight=FontWeight.Bold)
                    Text(if(it.desc.isBlank()) it.date else it.date + "  \u00b7  " + it.desc, fontSize=12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(if(it.type=="DEBIT") "OWES" else "PAID", color=if(it.type=="DEBIT") Color.Red else Color.Green, fontSize=12.sp)
                    Text("\u20b9${fmt(it.amount)}", fontWeight=FontWeight.Bold)
                }
                IconButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { deleteLedgerEntry(ctx, it.id) }
                        reload++
                    }
                }) { Icon(Icons.Default.Delete, "Del", tint = Color.Gray) }
            }
            Divider()
        }
        }
        item { Spacer(Modifier.height(50.dp)) }
    }
}

@Composable
fun StockAuditScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE) }
    var reload by remember { mutableStateOf(0) }
    var note by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var scanOpen by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    // the count is kept per model, not per unit: a shop counts boxes, not rows
    val countedByGroup = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var scanned by remember { mutableStateOf(setOf<String>()) }
    val stock by produceState(initialValue = emptyList<StockEntry>(), reload) { value = withContext(Dispatchers.IO) { loadStock(ctx) } }
    val audits by produceState(initialValue = emptyList<StockAudit>(), reload) { value = withContext(Dispatchers.IO) { loadAudits(ctx) } }

    fun groupKey(e: StockEntry): String = (e.model + " " + e.variant).trim().uppercase()
    val groups = remember(stock) {
        stock.groupBy { groupKey(it) }.toList().sortedBy { it.first }
    }
    fun bookOf(list: List<StockEntry>): Int = list.sumOf { it.qty }
    fun countedOf(key: String, list: List<StockEntry>): Int = countedByGroup[key]?.toIntOrNull() ?: bookOf(list)
    // A shop counts one shelf at a time. The chips narrow the list to a brand before the count
    // starts, so 34 models become six brands and the scroll becomes manageable.
    val brands = remember(stock) {
        stock.groupBy { it.brand.trim().ifBlank { "\u2014" } }
            .map { (b, list) -> Triple(b, list.map { e -> e.model + " " + e.variant }.toSet().size, list.sumOf { it.qty }) }
            .sortedByDescending { it.third }
    }
    // Level one of the count: the brands, with what each shelf holds. Built once per stock load.
    val brandList = remember(stock) {
        stock.groupBy { it.brand.trim().ifBlank { "\u2014" } }
            .map { (b, list) -> Triple(b, list.groupBy { groupKey(it) }, list.sumOf { it.qty }) }
            .sortedByDescending { it.third }
    }
    val shownGroups = remember(groups, query, brand) {
        val q = query.trim()
        groups.filter { (k, l) ->
            val b = l.first().brand.trim().ifBlank { "\u2014" }
            (brand.isBlank() || b == brand) &&
            (q.isBlank() || k.contains(q, true) || b.contains(q, true) ||
                l.any { e -> e.imeiList().any { s -> s.contains(q, true) } })
        }
    }

    if(scanOpen) BarcodeScannerDialog(onValue = { code ->
        scanOpen = false
        val hit = stock.firstOrNull { e -> e.imeiList().any { it.equals(code.trim(), true) } }
        if(hit == null) Toast.makeText(ctx, "That IMEI is not in stock", Toast.LENGTH_SHORT).show()
        else {
            val key = groupKey(hit)
            scanned = scanned + code.trim()
            val list = groups.firstOrNull { it.first == key }?.second ?: listOf(hit)
            val now = (countedByGroup[key]?.toIntOrNull() ?: bookOf(list)) 
            countedByGroup[key] = now.toString()
            Toast.makeText(ctx, hit.model + " counted", Toast.LENGTH_SHORT).show()
        }
    }, onClose = { scanOpen = false })

    LazyColumn(Modifier.padding(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("STOCK AUDIT", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { onDone() }) { Text("BACK") }
            }
            Text("Count by model. Anything different is recorded against " + activePerson(prefs) + ".",
                fontSize = 12.sp, color = Color.Gray)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(note, {note=it}, label={Text("Note (e.g. month end count)")}, modifier=Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                OutlinedTextField(query, { query = it }, label = { Text("Model or IMEI") },
                    modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(6.dp))
                Button(onClick = { scanOpen = true }, modifier = Modifier.padding(top = 4.dp)) { Text("SCAN", fontSize = 12.sp) }
            }
            if(brands.size > 1) {
                Spacer(Modifier.height(7.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    val chip: @Composable (String, String) -> Unit = { label, value ->
                        val on = brand == value
                        Button(onClick = { brand = if(on) "" else value },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.padding(end = 5.dp).height(32.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if(on) Color(0xFF2E7D32) else Color(0xFFEDEDED))) {
                            Text(label, fontSize = 11.sp, maxLines = 1,
                                color = if(on) Color.White else Color(0xFF1A1A1A))
                        }
                    }
                    chip("All " + groups.size, "")
                    brands.forEach { br -> chip(br.first + " " + br.second, br.first) }
                }
            }
            if(stock.isEmpty()) Column(Modifier.padding(top = 8.dp)) {
                Text("No stock to count.", fontSize = 13.sp)
                Text("An audit counts what is on the shelf. Receive stock first - Stock, then Received.",
                    fontSize = 12.sp, color = Color.Gray)
            }
        }

        if(brand.isBlank()) {
            // Level one: a row per brand, so the whole shelf is visible before a single count is
            // typed. Tap a brand to open its models.
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("BRAND", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1f))
                    Text("UNITS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(52.dp))
                    Text("", modifier = Modifier.width(50.dp))
                }
                Divider()
            }
            items(brandList, key = { it.first }) { br ->
                val b = br.first
                val gs = br.second
                val book = br.third
                var counted = 0
                for((k, l) in gs) counted += countedOf(k, l)
                val touched = gs.keys.any { countedByGroup[it] != null }
                val diff = counted - book
                Row(Modifier.fillMaxWidth().clickable { brand = b }.padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(gs.size.toString() + " model(s)" +
                             (if(touched) "  \u00b7  " + counted + " counted" else "  \u00b7  not counted yet"),
                            fontSize = 10.sp, color = if(touched) Color(0xFF2E7D32) else Color.Gray, maxLines = 1)
                    }
                    Text(book.toString(), fontSize = 13.sp, modifier = Modifier.width(52.dp))
                    Text(if(!touched) "\u2013" else (if(diff == 0) "\u2713" else (if(diff > 0) "+" else "") + diff),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if(!touched) Color.Gray else if(diff == 0) Color(0xFF2E7D32) else Color.Red,
                        modifier = Modifier.width(34.dp))
                    Text("\u203a", fontSize = 17.sp, color = Color.Gray, modifier = Modifier.width(16.dp))
                }
                Divider(color = Color(0x14000000))
            }
        } else {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("MODEL", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1f))
                Text("BOOK", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(38.dp))
                Text("COUNT", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(62.dp))
                Text("", modifier = Modifier.width(34.dp))
            }
            TextButton(onClick = { brand = "" }, contentPadding = PaddingValues(0.dp)) {
                Text("\u2039 all brands", fontSize = 11.sp)
            }
            Divider()
        }

        items(shownGroups, key = { it.first }) { (key, list) ->
            val book = bookOf(list)
            val counted = countedOf(key, list)
            val diff = counted - book
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(list.first().model, fontSize = 12.sp, maxLines = 1)
                    Text((if(list.first().variant.isBlank()) "" else list.first().variant + "  ") +
                         "\u20b9" + inr(list.first().cost) +
                         (if(scanned.isNotEmpty() && list.any { e -> e.imeiList().any { scanned.contains(it) } })
                             "  \u00b7 scanned" else ""),
                        fontSize = 9.sp, color = Color.Gray, maxLines = 1)
                }
                Text(book.toString(), fontSize = 12.sp, modifier = Modifier.width(38.dp))
                OutlinedTextField(
                    countedByGroup[key] ?: book.toString(),
                    { v -> countedByGroup[key] = v },
                    modifier = Modifier.width(62.dp).height(56.dp), singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Text(if(diff == 0) "\u2713" else (if(diff > 0) "+" else "") + diff,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = if(diff == 0) Color(0xFF2E7D32) else Color.Red, modifier = Modifier.width(34.dp))
            }
            Divider(color = Color(0x14000000))
        }
        }

        item {
            Spacer(Modifier.height(10.dp))
            val bookUnits = stock.sumOf { it.qty }
            var countedUnits = 0
            for((key, list) in groups) countedUnits += countedOf(key, list)
            val untouched = groups.count { countedByGroup[it.first] == null }
            val varianceValue = groups.sumOf { (key, list) -> (countedOf(key, list) - bookOf(list)) * list.first().cost }
            Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Book units", fontSize = 13.sp); Text(bookUnits.toString(), fontSize = 13.sp) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Counted units", fontSize = 13.sp); Text(countedUnits.toString(), fontSize = 13.sp) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Variance", fontWeight = FontWeight.Bold)
                    Text((countedUnits - bookUnits).toString() + " units  \u00b7  \u20b9" + fmt(varianceValue),
                        fontWeight = FontWeight.Bold, color = if(countedUnits == bookUnits) Color(0xFF2E7D32) else Color.Red)
                }
                if(untouched > 0 && untouched < groups.size)
                    Text(untouched.toString() + " of " + groups.size + " model(s) not counted yet",
                        fontSize = 11.sp, color = Color(0xFFB26A00))
                if(scanned.isNotEmpty()) Text(scanned.size.toString() + " unit(s) scanned", fontSize = 11.sp, color = Color(0xFF1565C0))
                Button(onClick = {
                    saving = true
                    scope.launch {
                        // the group count is allocated across its units: the first N are present
                        val lines = mutableListOf<AuditLine>()
                        for((key, list) in groups) {
                            var left = countedOf(key, list)
                            for(e in list) {
                                val present = Math.min(left, e.qty).coerceAtLeast(0)
                                left -= present
                                val missing = if(e.imeiList().size > present) e.imeiList().drop(present).joinToString(", ") else ""
                                lines.add(AuditLine(e.id, e.model, e.brand, e.qty, present, e.cost, missing))
                            }
                        }
                        val a = StockAudit(System.currentTimeMillis(),
                            SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date()),
                            activePerson(prefs), note.trim(), bookUnits, countedUnits, countedUnits - bookUnits,
                            stock.sumOf { it.cost * it.qty }, varianceValue, lines)
                        val ok = withContext(Dispatchers.IO) { saveAudit(ctx, a) }
                        saving = false
                        if(ok) {
                            Toast.makeText(ctx, "Audit saved. Stock corrected to the counted figures.", Toast.LENGTH_LONG).show()
                            countedByGroup.clear(); scanned = setOf(); note = ""; reload++
                        } else {
                            Toast.makeText(ctx, "Could not save the audit", Toast.LENGTH_LONG).show()
                        }
                    }
                }, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text(if(saving) "SAVING..." else "SAVE AUDIT") }
            }}
        }

        if(audits.isNotEmpty()) item {
            Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
                Text("Previous audits", fontWeight = FontWeight.Bold)
                audits.take(10).forEach { a ->
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(a.date + "  \u00b7  " + a.countedBy, fontSize = 13.sp)
                        Text("book " + a.bookUnits + " \u00b7 counted " + a.countedUnits + " \u00b7 variance " + a.varianceUnits +
                             "  (\u20b9" + fmt(a.varianceValue) + ")" + (if(a.note.isBlank()) "" else "  \u00b7  " + a.note),
                            fontSize = 11.sp, color = if(a.varianceUnits == 0) Color.Gray else Color.Red)
                    }
                    Divider()
                }
            }}
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// A scanner that belongs to the app: camera preview, live detection, first code wins.
// It needs no Play Services and no download, so it opens instantly and works offline.
@androidx.camera.core.ExperimentalGetImage
@Composable
fun BarcodeScannerDialog(onValue: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val found = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val hasCamera = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    LaunchedEffect(Unit) {
        if(!hasCamera) requestCameraPermission(ctx)
    }
    Dialog(onDismissRequest = { onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    val view = PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
                    val executor = Executors.newSingleThreadExecutor()
                    val scanner = BarcodeScanning.getClient()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analysis.setAnalyzer(executor) { proxy ->
                        val media = proxy.image
                        if(media == null || found.get()) { proxy.close() } else {
                            val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                            scanner.process(input)
                                .addOnSuccessListener { codes ->
                                    val v = codes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                    if(v != null && found.compareAndSet(false, true)) onValue(v)
                                }
                                .addOnCompleteListener { proxy.close() }
                        }
                    }
                    val future = ProcessCameraProvider.getInstance(c)
                    future.addListener({
                        try {
                            val provider = future.get()
                            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        } catch(e: Exception) {
                            Toast.makeText(c, "Camera unavailable: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
                        }
                    }, androidx.core.content.ContextCompat.getMainExecutor(c))
                    view
                })
            Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("SCAN", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    TextButton(onClick = { onClose() }) { Text("CLOSE", color = Color.White) }
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().height(150.dp).border(2.dp, Color(0xFF2E7D32)))
                Spacer(Modifier.height(10.dp))
                Text("Hold the barcode inside the box", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

// Type and the matches appear as you go, floating over the page so nothing is clipped.
// It reads the master live, so a model added in Stock Master shows up here at once.
@Composable
fun AutoSuggestField(label: String, value: String, onValueChange: (String) -> Unit, options: List<String>,
                     onPick: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                     allowNew: Boolean = false, noteOf: ((String) -> String)? = null) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val q = value.trim()
    val hits = if(q.isEmpty()) emptyList() else options.filter { it.contains(q, true) }.take(8)
    val exact = options.any { it.equals(q, true) }
    Box(modifier) {
        OutlinedTextField(value, onValueChange, label = { Text(label) },
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            singleLine = true, enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrect = false,
                keyboardType = KeyboardType.Text, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None),
            keyboardActions = KeyboardActions(onSearch = { focused = false }))
        DropdownMenu(
            expanded = focused && q.isNotEmpty() && (hits.isNotEmpty() || (allowNew && !exact)),
            onDismissRequest = { focused = false },
            // focusable = true (the default) takes focus from the field and the keyboard shuts
            properties = PopupProperties(focusable = false)) {
            hits.forEach { o ->
                DropdownMenuItem(
                    text = { Column {
                        Text(o, fontSize = 14.sp)
                        if(noteOf != null) Text(noteOf(o), fontSize = 11.sp, color = Color.Gray)
                    } },
                    onClick = { onPick(o); focused = false; focusManager.clearFocus() })
            }
            if(allowNew && !exact) DropdownMenuItem(
                text = { Text("+ Use \"" + q + "\" as new", fontSize = 14.sp, color = Color(0xFFB26A00), fontWeight = FontWeight.Bold) },
                onClick = { onPick(q); focused = false; focusManager.clearFocus() })
        }
    }
}

// A searchable dropdown: tap the field, search, pick. Used wherever a value must come
// from the master rather than be typed, so a brand cannot be invented by a typo.
@Composable
fun PickerField(label: String, value: String, options: List<String>, onPick: (String) -> Unit,
                modifier: Modifier = Modifier, allowClear: Boolean = false, allowNew: Boolean = false) {
    var expanded by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    OutlinedButton(onClick = { expanded = true; q = "" }, modifier = modifier.height(52.dp)) {
        Text(if(value.isBlank()) label else value, fontSize = 14.sp, maxLines = 1)
    }
    if(expanded) Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.8f).background(Color.White)) {
            Column(Modifier.padding(14.dp).fillMaxSize()) {
                Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(q, {q=it}, label={Text("Search")}, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                val hits = options.filter { q.isBlank() || it.contains(q.trim(), true) }
                Text(if(hits.size > 60) "60 of " + hits.size + " - keep typing" else hits.size.toString() + " shown",
                    fontSize = 11.sp, color = Color.Gray)
                val typed = q.trim()
                if(allowNew && typed.isNotEmpty() && options.none { it.equals(typed, true) })
                    Text("+ Use \"" + typed + "\" as new", fontSize = 14.sp, color = Color(0xFFB26A00), fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(typed); expanded = false }.padding(vertical = 8.dp))
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    items(hits.take(60)) { o ->
                        Text(o, fontSize = 15.sp, modifier = Modifier.fillMaxWidth()
                            .clickable { onPick(o); expanded = false }
                            .padding(vertical = 8.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    if(allowClear) TextButton(onClick = { onPick(""); expanded = false }) { Text("CLEAR") }
                    TextButton(onClick = { expanded = false }) { Text("CANCEL") }
                }
            }
        }
    }
}

@Composable
fun StockMasterScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    var tab by rememberSaveable { mutableStateOf("models") }

    // search-first: nothing is listed until you ask, because there may be thousands
    var q by rememberSaveable { mutableStateOf("") }
    var fBrand by rememberSaveable { mutableStateOf("") }
    var fCat by rememberSaveable { mutableStateOf("") }
    var fOnlyNoSku by rememberSaveable { mutableStateOf(false) }

    var brandQ by rememberSaveable { mutableStateOf("") }
    var catQ by rememberSaveable { mutableStateOf("") }
    var distQ by rememberSaveable { mutableStateOf("") }

    var newBrand by rememberSaveable { mutableStateOf("") }
    var newCat by rememberSaveable { mutableStateOf("") }
    var newDist by rememberSaveable { mutableStateOf("") }
    var newDistLimit by rememberSaveable { mutableStateOf("") }
    // a new distributor inherits the credit days you already work on, not a silent 30
    var newDistDays by rememberSaveable { mutableStateOf("") }

    var newModelBrand by rememberSaveable { mutableStateOf("") }
    var newModelName by rememberSaveable { mutableStateOf("") }
    var newModelCat by rememberSaveable { mutableStateOf("Mobile") }
    var showAddProduct by remember { mutableStateOf(false) }
    var showMatrix by remember { mutableStateOf(false) }
    var modelOpen by remember { mutableStateOf(setOf<Long>()) }
    var matrixQ by remember { mutableStateOf("") }
    var newModelVariant by rememberSaveable { mutableStateOf("") }
    var newModelSku by rememberSaveable { mutableStateOf("") }
    var newModelCode by rememberSaveable { mutableStateOf("") }
    var newModelMrp by rememberSaveable { mutableStateOf("") }
    var newModelGst by rememberSaveable { mutableStateOf("18") }
    var newModelHsn by rememberSaveable { mutableStateOf("") }
    var skuForModel by remember { mutableStateOf<Model?>(null) }
    var skuCode by remember { mutableStateOf("") }
    var coverFor by remember { mutableStateOf("") }
    var coverBrand by remember { mutableStateOf("") }
    var coverCats by remember { mutableStateOf(setOf<String>()) }

    val brands by produceState(initialValue = emptyList<String>(), reload) { value = withContext(Dispatchers.IO) { loadBrands(ctx) } }
    val cats by produceState(initialValue = emptyList<String>(), reload) { value = withContext(Dispatchers.IO) { loadCategories(ctx) } }
    val dists by produceState(initialValue = emptyList<Distributor>(), reload) { value = withContext(Dispatchers.IO) { loadDistributors(ctx) } }
    val models by produceState(initialValue = emptyList<Model>(), reload) { value = withContext(Dispatchers.IO) { loadModels(ctx) } }
    val skus by produceState(initialValue = emptyList<SkuInfo>(), reload) { value = withContext(Dispatchers.IO) { loadSkus(ctx) } }

    fun skusOf(m: Model): List<SkuInfo> = skus.filter { it.model.equals(m.name, true) && it.brand.equals(m.brand, true) }
    fun matches(m: Model): Boolean {
        val skuText = skusOf(m).joinToString(" ") { it.sku }
        val hay = (m.brand + " " + m.name + " " + m.category + " " + skuText).lowercase()
        if(q.isNotBlank() && !q.trim().lowercase().split(" ").all { hay.contains(it) }) return false
        if(fBrand.isNotBlank() && !m.brand.equals(fBrand, true)) return false
        if(fCat.isNotBlank() && !m.category.equals(fCat, true)) return false
        if(fOnlyNoSku && skusOf(m).isNotEmpty()) return false
        return true
    }

    if(skuForModel != null) AlertDialog(
        onDismissRequest = { skuForModel = null },
        title = { Text("Add a SKU") },
        text = { Column {
            Text("Brand: " + (skuForModel?.brand ?: "") + "   Model: " + (skuForModel?.name ?: ""), fontSize = 12.sp, color = Color.Gray)
            OutlinedTextField(skuCode, {skuCode=it}, label={Text("SKU from the box, e.g. E556B 8/128")}, modifier=Modifier.fillMaxWidth())
            Text("The model already says 8/128, so only the SKU is needed here.", fontSize = 11.sp, color = Color.Gray)
        } },
        confirmButton = { TextButton(onClick = {
            val m = skuForModel
            if(m != null && skuCode.isNotBlank()) {
                scope.launch {
                    val err = withContext(Dispatchers.IO) {
                        saveSku(ctx, SkuInfo(skuCode.trim(), m.brand, m.category, m.name, "", "", 18.0, 0.0, identTypeFor(m.category)))
                    }
                    if(err == null) {
                        skuForModel = null; skuCode = ""; reload++
                        Toast.makeText(ctx, "SKU " + skuCode.trim() + " saved under " + m.name, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(ctx, "Could not save the SKU: " + err, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }) { Text("SAVE SKU") } },
        dismissButton = { TextButton(onClick = { skuForModel = null }) { Text("CANCEL") } }
    )

    if(coverFor.isNotBlank()) Dialog(
        onDismissRequest = { coverFor = "" },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        // a fixed-height card, so the lists inside get a real viewport and can scroll
        Card(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.88f).background(Color.White)) {
            Column(Modifier.padding(16.dp).fillMaxSize()) {
                Text("What does " + coverFor + " supply?", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("Step 1: tap the brand. Step 2: tick the categories he supplies.", fontSize = 12.sp, color = Color.Gray)
                Spacer(Modifier.height(6.dp))
                PickerField("Tap to choose the brand", coverBrand, brands, { coverBrand = it }, Modifier.fillMaxWidth())
                val brandHits = brands.filter { it.contains(coverBrand, true) && coverBrand.isNotBlank() }
                if(brandHits.isNotEmpty()) {
                    Text("Tap to select", fontSize = 11.sp, color = Color.Gray)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 96.dp)) {
                        items(brandHits.take(20)) { b ->
                            Text(b, fontSize = 14.sp, modifier = Modifier.fillMaxWidth()
                                .clickable { coverBrand = b }
                                .padding(vertical = 5.dp))
                        }
                    }
                }
                if(coverBrand.isNotBlank() && brands.any { it.equals(coverBrand.trim(), true) })
                    Text("Selected: " + coverBrand.trim().uppercase(), fontSize = 12.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                Divider(Modifier.padding(vertical = 6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Step 2: categories", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(coverCats.size.toString() + " ticked", fontSize = 12.sp, color = Color(0xFF2E7D32))
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    items(cats) { cat ->
                        val on = coverCats.contains(cat)
                        Row(Modifier.fillMaxWidth()
                            .clickable { coverCats = if(on) coverCats - cat else coverCats + cat }
                            .padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = on, onCheckedChange = { coverCats = if(on) coverCats - cat else coverCats + cat })
                            Text(cat, fontSize = 14.sp)
                        }
                    }
                }
                Text(if(coverBrand.isBlank() || coverCats.isEmpty())
                        "Choose a brand and tick at least one category"
                     else coverFor + " \u2192 " + coverBrand.trim().uppercase() + " \u00b7 " + coverCats.joinToString(", "),
                    fontSize = 11.sp, color = if(coverBrand.isBlank() || coverCats.isEmpty()) Color(0xFFB26A00) else Color(0xFF2E7D32))
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    TextButton(onClick = { coverFor = ""; coverBrand = ""; coverCats = emptySet() }) { Text("CANCEL") }
                    Button(onClick = {
                        if(coverBrand.isNotBlank() && coverCats.isNotEmpty()) {
                            scope.launch {
                                withContext(Dispatchers.IO) { saveCoverage(ctx, coverFor, coverBrand.trim().uppercase(), coverCats.toList()) }
                                coverFor = ""; coverBrand = ""; coverCats = emptySet(); reload++
                            }
                        } else Toast.makeText(ctx, "Choose a brand and at least one category", Toast.LENGTH_SHORT).show()
                    }, enabled = coverBrand.isNotBlank() && coverCats.isNotEmpty()) { Text("SAVE") }
                }
            }
        }
    }

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("STOCK MASTER", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onDone() }) { Text("BACK") }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            listOf("models" to "Models", "brands" to "Brands", "distributors" to "Distributors").forEach { (id, label) ->
                Button(onClick = { tab = id }, modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if(tab == id) Color(0xFF2E7D32) else Color.LightGray)) {
                    Text(label, fontSize = 11.sp, maxLines = 1, color = if(tab == id) Color.White else Color.Black)
                }
            }
        }

        if(showMatrix) Dialog(onDismissRequest = { showMatrix = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val allSkus = loadSkus(ctx)
            Card(Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.92f).background(Color.White)) {
                Column(Modifier.padding(10.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Product matrix", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        TextButton(onClick = { showMatrix = false }) { Text("CLOSE") }
                    }
                    OutlinedTextField(matrixQ, { matrixQ = it }, label = { Text("Search brand, model, variant or SKU") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    val rows = allSkus.filter { k -> matrixQ.isBlank() ||
                        k.brand.contains(matrixQ.trim(), true) || k.model.contains(matrixQ.trim(), true) ||
                        k.variant.contains(matrixQ.trim(), true) || k.sku.contains(matrixQ.trim(), true) }
                    Text(rows.size.toString() + " of " + allSkus.size + " product(s)", fontSize = 11.sp, color = Color.Gray)
                    Spacer(Modifier.height(3.dp))
                    // a real table: one shared scroll, so the header moves with the rows
                    val hScroll = rememberScrollState()
                    val colBrand = 84.dp; val colModel = 150.dp; val colVar = 84.dp
                    val colSku = 140.dp; val colMrp = 74.dp; val colGst = 40.dp; val colHsn = 92.dp
                    val tableWidth = colBrand + colModel + colVar + colSku + colMrp + colGst + colHsn
                    Row(Modifier.fillMaxWidth().background(Color(0xFFE8EDE8)).horizontalScroll(hScroll)) {
                        Column(Modifier.width(tableWidth)) {
                            Row(Modifier.padding(vertical = 5.dp)) {
                                Text("BRAND", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colBrand))
                                Text("MODEL", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colModel))
                                Text("VARIANT", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colVar))
                                Text("SKU", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colSku))
                                Text("MRP", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colMrp))
                                Text("GST", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colGst))
                                Text("HSN", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(colHsn))
                            }
                        }
                    }
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(rows.take(500)) { k ->
                            Row(Modifier.horizontalScroll(hScroll).padding(vertical = 3.dp)) {
                                Column(Modifier.width(tableWidth)) {
                                    Row {
                                        Text(k.brand, fontSize = 11.sp, modifier = Modifier.width(colBrand), maxLines = 1)
                                        Text(k.model, fontSize = 11.sp, modifier = Modifier.width(colModel), maxLines = 1)
                                        Text(if(k.variant.isBlank()) "-" else k.variant, fontSize = 11.sp, modifier = Modifier.width(colVar), maxLines = 1)
                                        Text(k.sku, fontSize = 11.sp, modifier = Modifier.width(colSku), maxLines = 1)
                                        Text(if(k.mrp > 0.0) inr(k.mrp) else "-", fontSize = 11.sp, modifier = Modifier.width(colMrp), maxLines = 1)
                                        Text(if(k.gstRate == k.gstRate.toLong().toDouble()) k.gstRate.toLong().toString() else k.gstRate.toString(),
                                            fontSize = 11.sp, modifier = Modifier.width(colGst), maxLines = 1)
                                        Text(k.hsn, fontSize = 11.sp, modifier = Modifier.width(colHsn), maxLines = 1)
                                    }
                                }
                            }
                            Divider(color = Color(0x22000000))
                        }
                    }
                    Text("Swipe sideways to read the full row.", fontSize = 10.sp, color = Color.Gray)
                }
            }
        }

        if(showAddProduct) Dialog(onDismissRequest = { showAddProduct = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Card(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f).background(Color.White)) {
                Column(Modifier.padding(14.dp).fillMaxSize().verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Add a product", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        TextButton(onClick = { showAddProduct = false }) { Text("CLOSE") }
                    }
                    Text("A model can hold many variants; each variant is one sellable product with its own SKU.",
                        fontSize = 11.sp, color = Color.Gray)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PickerField("Brand", newModelBrand, brands, { newModelBrand = it }, Modifier.weight(1f))
                        Spacer(Modifier.width(4.dp))
                        PickerField("Category", newModelCat, cats, { newModelCat = it }, Modifier.weight(1f))
                    }
                    AutoSuggestField("Model, e.g. GALAXY A23 5G", newModelName, { newModelName = it },
                        if(newModelBrand.isBlank()) emptyList()
                        else loadModels(ctx).filter { it.brand.equals(newModelBrand, true) }.map { it.name }.distinct().sorted(),
                        { newModelName = it }, Modifier.fillMaxWidth(), allowNew = true)
                    AutoSuggestField(variantLabel(newModelCat), newModelVariant, { newModelVariant = it },
                        if(newModelName.isBlank()) emptyList()
                        else loadSkus(ctx).filter { it.model.equals(newModelName.trim(), true) }.map { it.variant }
                            .filter { it.isNotBlank() }.distinct().sorted(),
                        { newModelVariant = it }, Modifier.fillMaxWidth(), allowNew = true)
                    OutlinedTextField(newModelCode, { newModelCode = it.uppercase() },
                        label = { Text("Brand model code (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Text("From the scheme letter or the price list, e.g. A576BG. When it is filled, a scheme or a price list matches this product exactly instead of by name.",
                        fontSize = 10.sp, color = Color.Gray)
                    AutoSuggestField("SKU from the box, e.g. A235B 8/128", newModelSku, { newModelSku = it },
                        if(newModelName.isBlank()) emptyList()
                        else loadSkus(ctx).filter { it.model.equals(newModelName.trim(), true) &&
                            (newModelVariant.isBlank() || it.variant.equals(newModelVariant.trim(), true)) }.map { it.sku }.sorted(),
                        { newModelSku = it }, Modifier.fillMaxWidth(), allowNew = true)
                    Row(Modifier.fillMaxWidth()) {
                        OutlinedTextField(newModelMrp, { newModelMrp = it }, label = { Text("MRP") }, modifier = Modifier.weight(1f),
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Spacer(Modifier.width(4.dp))
                        OutlinedTextField(newModelGst, { newModelGst = it }, label = { Text("GST %") }, modifier = Modifier.weight(0.6f), singleLine = true)
                        Spacer(Modifier.width(4.dp))
                        OutlinedTextField(newModelHsn, { newModelHsn = it }, label = { Text("HSN") }, modifier = Modifier.weight(0.8f), singleLine = true)
                    }
                    if(newModelBrand.isNotBlank() && newModelName.isNotBlank() && newModelSku.isNotBlank())
                        Text(newModelBrand + "  \u2192  " + newModelName.trim() +
                             (if(newModelVariant.isBlank()) "" else "  \u2192  " + newModelVariant.trim()) +
                             "  \u2192  " + newModelSku.trim(), fontSize = 11.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                    Button(onClick = {
                        if(newModelBrand.isBlank() || newModelName.isBlank() || newModelSku.isBlank()) {
                            Toast.makeText(ctx, "Brand, model and SKU are needed", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        scope.launch {
                            val err = withContext(Dispatchers.IO) {
                                saveModel(ctx, Model(0, newModelBrand, newModelCat, newModelName.trim()))
                                saveSku(ctx, SkuInfo(newModelSku.trim(), newModelBrand, newModelCat, newModelName.trim(),
                                    newModelVariant.trim(), newModelHsn.trim(), newModelGst.toDoubleOrNull() ?: 18.0,
                                    newModelMrp.toDoubleOrNull() ?: 0.0, identTypeFor(newModelCat), newModelCode.trim().uppercase()))
                            }
                            Toast.makeText(ctx, err ?: "Product saved: " + newModelName.trim() +
                                (if(newModelVariant.isBlank()) "" else " " + newModelVariant.trim()), Toast.LENGTH_LONG).show()
                            if(err == null) {
                                newModelName = ""; newModelVariant = ""; newModelSku = ""; newModelMrp = ""; newModelCode = ""
                                showAddProduct = false; reload++
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("ADD PRODUCT") }
                }
            }
        }

        if(tab == "models") {
            Card(Modifier.padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Find a product", fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(models.size.toString() + " models \u00b7 " + countRows(ctx, "skus") + " SKUs", fontSize = 11.sp, color = Color.Gray)
                }
                OutlinedTextField(q, {q=it}, label={Text("Search model, SKU, variant or brand")}, modifier=Modifier.fillMaxWidth(),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    PickerField("Brand", fBrand, brands, { fBrand = it }, Modifier.weight(1f), allowClear = true)
                    Spacer(Modifier.width(4.dp))
                    PickerField("Category", fCat, cats, { fCat = it }, Modifier.weight(1f), allowClear = true)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = fOnlyNoSku, onCheckedChange = { fOnlyNoSku = it })
                    Text("Only models with no SKU", fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { q=""; fBrand=""; fCat=""; fOnlyNoSku=false }) { Text("CLEAR", fontSize = 11.sp) }
                }
                val asking = q.isNotBlank() || fBrand.isNotBlank() || fCat.isNotBlank() || fOnlyNoSku
                if(!asking) {
                    Text("Type a model, a variant, an SKU or a brand to begin.", fontSize = 12.sp, color = Color.Gray)
                    Text("Or pick a brand above to see everything it makes.", fontSize = 11.sp, color = Color.Gray)
                } else {
                    val hits = models.filter { matches(it) }
                    val shown = hits.take(20)
                    Text(if(hits.size > shown.size) shown.size.toString() + " of " + hits.size + " - keep typing to narrow"
                         else hits.size.toString() + " model(s)", fontSize = 11.sp, color = Color.Gray)
                    Spacer(Modifier.height(4.dp))
                    shown.forEach { m ->
                        val its = skusOf(m)
                        val open = modelOpen.contains(m.id)
                        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Row(Modifier.fillMaxWidth().clickable { modelOpen = if(open) modelOpen - m.id else modelOpen + m.id },
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.brand + "  " + m.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    val variants = its.map { it.variant }.filter { it.isNotBlank() }.distinct()
                                    Text(m.category + "  \u00b7  " + (if(its.isEmpty()) "no SKU yet"
                                            else variants.size.toString() + (if(variants.size == 1) " variant" else " variants") +
                                                 "  \u00b7  " + its.size + (if(its.size == 1) " SKU" else " SKUs")),
                                        fontSize = 11.sp, color = if(its.isEmpty()) Color(0xFFB26A00) else Color.Gray)
                                }
                                Text(if(open) "\u25b2" else "\u25bc", fontSize = 12.sp, color = Color.Gray)
                                TextButton(onClick = { skuForModel = m; skuCode = "" }) { Text("+ SKU", fontSize = 11.sp) }
                                Text("\u00d7", fontSize = 13.sp, color = Color.Red, modifier = Modifier.clickable {
                                    scope.launch { withContext(Dispatchers.IO) { deleteModel(ctx, m.id) }; reload++ }
                                }.padding(horizontal = 6.dp))
                            }
                            if(open) its.groupBy { it.variant.trim() }.toList().sortedBy { it.first.lowercase() }.forEach { vg ->
                                Text("      " + (if(vg.first.isBlank()) "(no variant)" else vg.first) +
                                     (if(vg.first.isBlank()) "" else "  \u2192  ") +
                                     vg.second.joinToString(", ") { it.sku } +
                                     (if(vg.second.first().mrp > 0.0) "  \u00b7  MRP \u20b9" + inr(vg.second.first().mrp) else ""),
                                    fontSize = 11.sp, color = Color(0xFF2E7D32))
                            }
                        }
                        Divider()
                    }
                }
            }}

            Row(Modifier.fillMaxWidth()) {
                Button(onClick = { showAddProduct = true }, modifier = Modifier.weight(1f)) { Text("+ ADD A PRODUCT", fontSize = 13.sp) }
                Spacer(Modifier.width(5.dp))
                OutlinedButton(onClick = { showMatrix = true }, modifier = Modifier.weight(1f)) { Text("PRODUCT MATRIX", fontSize = 13.sp) }
            }
        }

        if(tab == "brands") {
            Card(Modifier.padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) {
                Text("Brands (" + brands.size + ")", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(brandQ, {brandQ=it}, label={Text("Search brand")}, modifier=Modifier.fillMaxWidth())
                val shown = brands.filter { brandQ.isBlank() || it.contains(brandQ.trim(), true) }.take(40)
                Text(if(shown.size < brands.filter { brandQ.isBlank() || it.contains(brandQ.trim(), true) }.size) "40 of many - keep typing" else shown.size.toString() + " shown",
                    fontSize = 11.sp, color = Color.Gray)
                shown.forEach { b ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(b, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("\u00d7", fontSize = 14.sp, color = Color.Red, modifier = Modifier.clickable {
                            scope.launch { withContext(Dispatchers.IO) { deleteBrand(ctx, b) }; reload++ }
                        }.padding(horizontal = 8.dp))
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(newBrand, {newBrand=it}, label={Text("Add brand")}, modifier=Modifier.weight(1f))
                    Button(onClick = {
                        val name = newBrand
                        scope.launch {
                            val added = withContext(Dispatchers.IO) { addBrand(ctx, name) }
                            Toast.makeText(ctx, if(added) name.trim().uppercase() + " added" else name.trim().uppercase() + " is already in the list", Toast.LENGTH_SHORT).show()
                            newBrand = ""; reload++
                        }
                    }) { Text("ADD") }
                }
            }}

            Card(Modifier.padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) {
                Text("Categories (" + cats.size + ")", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(catQ, {catQ=it}, label={Text("Search category")}, modifier=Modifier.fillMaxWidth())
                cats.filter { catQ.isBlank() || it.contains(catQ.trim(), true) }.take(40).forEach { c ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(c, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("\u00d7", fontSize = 14.sp, color = Color.Red, modifier = Modifier.clickable {
                            scope.launch { withContext(Dispatchers.IO) { deleteCategory(ctx, c) }; reload++ }
                        }.padding(horizontal = 8.dp))
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(newCat, {newCat=it}, label={Text("Add category")}, modifier=Modifier.weight(1f))
                    Button(onClick = {
                        val name = newCat
                        scope.launch {
                            val added = withContext(Dispatchers.IO) { addCategory(ctx, name) }
                            Toast.makeText(ctx, if(added) name.trim() + " added" else name.trim() + " is already in the list", Toast.LENGTH_SHORT).show()
                            newCat = ""; reload++
                        }
                    }) { Text("ADD") }
                }
            }}
        }

        if(tab == "distributors") {
            Card(Modifier.padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) {
                Text("Distributors (" + dists.size + ")", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(distQ, {distQ=it}, label={Text("Search distributor")}, modifier=Modifier.fillMaxWidth())
                dists.filter { distQ.isBlank() || it.name.contains(distQ.trim(), true) }.forEach { d ->
                    val cover = loadCoverage(ctx, d.name)
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("limit \u20b9" + fmt(d.creditLimit) + "  \u00b7  " + d.creditDays + " days", fontSize = 11.sp, color = Color.Gray)
                            }
                            TextButton(onClick = { coverFor = d.name; coverBrand = ""; coverCats = emptySet() }) { Text("SUPPLIES", fontSize = 11.sp) }
                            Text("\u00d7", fontSize = 14.sp, color = Color.Red, modifier = Modifier.clickable {
                                scope.launch { withContext(Dispatchers.IO) { deleteDistributor(ctx, d.id) }; reload++ }
                            }.padding(horizontal = 6.dp))
                        }
                        if(cover.isEmpty()) Text("Nothing set yet - tap SUPPLIES", fontSize = 11.sp, color = Color(0xFFB26A00))
                        else cover.forEach { pair ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(pair.first + " \u2192 " + pair.second.replace(",", ", "), fontSize = 11.sp, color = Color(0xFF2E7D32), modifier = Modifier.weight(1f))
                                Text("\u00d7", fontSize = 13.sp, color = Color.Red, modifier = Modifier.clickable {
                                    scope.launch { withContext(Dispatchers.IO) { deleteCoverage(ctx, d.name, pair.first) }; reload++ }
                                }.padding(horizontal = 6.dp))
                            }
                        }
                    }
                    Divider()
                }
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(newDist, {newDist=it}, label={Text("Name")}, modifier=Modifier.weight(1.3f), singleLine = true)
                    Spacer(Modifier.width(4.dp))
                    OutlinedTextField(newDistLimit, {newDistLimit=it}, label={Text("Credit \u20b9")}, modifier=Modifier.weight(1f), singleLine = true)
                    Spacer(Modifier.width(4.dp))
                    val defaultDays = loadDistributors(ctx).map { it.creditDays }.filter { it > 0 }
                        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 30
                    OutlinedTextField(newDistDays, {newDistDays=it}, label={Text("Days")}, modifier=Modifier.weight(0.7f), singleLine = true,
                        placeholder={Text(defaultDays.toString())})
                }
                Button(onClick = {
                    if(newDist.isNotBlank()) {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val days = newDistDays.toIntOrNull()
                                    ?: loadDistributors(ctx).map { it.creditDays }.filter { it > 0 }
                                        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 30
                                saveDistributor(ctx, Distributor(0, newDist.trim(), "", "", "", newDistLimit.toDoubleOrNull() ?: 0.0,
                                    days, "", true))
                            }
                            newDist=""; newDistLimit=""; newDistDays=""; reload++
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("ADD DISTRIBUTOR") }
            }}
        }
    }
}

@Composable
fun GrnScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var reload by remember { mutableStateOf(0) }
    var showReceive by rememberSaveable { mutableStateOf(false) }
    var serialTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    val grns by produceState(initialValue = emptyList<Grn>(), reload) { value = withContext(Dispatchers.IO) { loadGrns(ctx) } }

    if(showReceive) {
        ReceiveScreen(onDone = { showReceive = false; reload++ }, onSavedGrn = { id ->
            showReceive = false
            val first = grnLines(ctx, id).firstOrNull { (_, l) ->
                needsIdent(l.identType) && unitsForGrn(ctx, id).any { it.status == "PENDING" && it.sku == l.sku }
            }
            if(first != null) serialTarget = id to first.first
            reload++
        })
        return
    }
    if(serialTarget != null) {
        SerialScreen(serialTarget!!.first, serialTarget!!.second) { serialTarget = null; reload++ }
        return
    }

    LazyColumn(Modifier.padding(16.dp)) {
        item { Column {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("RECEIVED (GRN)", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onDone() }) { Text("BACK") }
        }
        Text("One challan, one brand, one number. A GRN is pending until its serials are entered.", fontSize = 12.sp, color = Color.Gray)
        Spacer(Modifier.height(6.dp))
        Button(onClick = { showReceive = true }, modifier = Modifier.fillMaxWidth()) { Text("NEW RECEIPT") }
        Spacer(Modifier.height(8.dp))
        if(grns.isEmpty()) Column {
            Text("Nothing received yet.", fontSize = 13.sp)
            Text("A GRN is made from a distributor's challan: Stock, then Received, then NEW RECEIPT.",
                fontSize = 12.sp, color = Color.Gray)
        }
        } }
        items(grns) { g ->
            Card(Modifier.padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(g.no, fontWeight = FontWeight.Bold)
                    Text("\u20b9" + fmt(g.total), fontWeight = FontWeight.Bold)
                }
                Text(g.date + "  \u00b7  " + g.distributor + (if(g.brand.isBlank()) "" else "  \u00b7  " + g.brand), fontSize = 12.sp, maxLines = 1)
                val pending = pendingUnitCount(ctx, g.id)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(if(pending > 0) "PENDING " + pending + " serials" else "POSTED \u00b7 stock in",
                        fontSize = 12.sp, color = if(pending > 0) Color(0xFFB26A00) else Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                    if(pending > 0) TextButton(onClick = {
                        val line = grnLines(ctx, g.id).firstOrNull { l -> unitsForGrn(ctx, g.id).any { it.status == "PENDING" && it.sku == l.second.sku } }
                        if(line != null) serialTarget = g.id to line.first
                    }) { Text("ENTER SERIALS", fontSize = 12.sp) }
                }
                grnLines(ctx, g.id).forEach { (_, l) ->
                    Text(l.model + (if(l.variant.isBlank()) "" else " " + l.variant) + "  \u00d7 " + l.units + "  \u00b7  " + l.sku + "  \u00b7  \u20b9" + inr(l.price), fontSize = 11.sp, color = Color.Gray, maxLines = 1)
                }
            }}
        }
    }
}

@Composable
fun ReceiveScreen(onDone: () -> Unit, onSavedGrn: (Long) -> Unit = { onDone() }) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var dist by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    var no by rememberSaveable { mutableStateOf("") }
    var docType by rememberSaveable { mutableStateOf("Challan") }
    var paper by rememberSaveable { mutableStateOf("") }
    var pickDist by remember { mutableStateOf(false) }
    var pickBrand by remember { mutableStateOf(false) }
    var brandQuery by remember { mutableStateOf("") }
    var distQuery by remember { mutableStateOf("") }
    var lSku by rememberSaveable { mutableStateOf("") }
    var lModel by rememberSaveable { mutableStateOf("") }
    var lVariant by rememberSaveable { mutableStateOf("") }
    var lHsn by rememberSaveable { mutableStateOf("") }
    var lGst by rememberSaveable { mutableStateOf("18") }
    var lUnits by rememberSaveable { mutableStateOf("1") }
    var lPrice by rememberSaveable { mutableStateOf("") }
    var lines by remember { mutableStateOf(listOf<GrnLine>()) }
    var newSkuFor by remember { mutableStateOf<String?>(null) }
    var nsModel by remember { mutableStateOf("") }
    var nsVariant by remember { mutableStateOf("") }
    var nsMrp by remember { mutableStateOf("") }
    var nsCategory by remember { mutableStateOf("Mobile") }
    var nsHsn by remember { mutableStateOf("") }
    var nsGst by remember { mutableStateOf("18") }
    var saving by remember { mutableStateOf(false) }
    val dists by produceState(initialValue = emptyList<Distributor>(), ctx) { value = withContext(Dispatchers.IO) { loadDistributors(ctx) } }
    val brands by produceState(initialValue = emptyList<String>(), ctx) { value = withContext(Dispatchers.IO) { loadBrands(ctx) } }
    val cats by produceState(initialValue = emptyList<String>(), ctx) { value = withContext(Dispatchers.IO) { loadCategories(ctx) } }

    val taxable = lines.sumOf { it.units * it.price }
    val gstTotal = lines.sumOf { it.units * it.price * it.gstRate / 100.0 }
    val total = taxable + gstTotal
    val paperVal = paper.toDoubleOrNull() ?: 0.0
    val gap = if(paperVal <= 0.0) 0.0 else paperVal - total

    if(pickDist) AlertDialog(
        onDismissRequest = { pickDist = false },
        title = { Text("Distributor") },
        text = { Column {
            if(dists.isEmpty()) Text("No distributors yet. Add one under Stock \u2192 MASTER.", fontSize = 13.sp)
            if(dists.size > 6) OutlinedTextField(distQuery, {distQuery=it}, label={Text("Search")}, modifier=Modifier.fillMaxWidth())
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 360.dp)) {
                dists.filter { distQuery.isBlank() || it.name.contains(distQuery.trim(), true) }.forEach { d ->
                    Text(d.name, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { dist = d.name; pickDist = false; distQuery = "" }.padding(vertical = 6.dp))
                }
            }
        } },
        confirmButton = { TextButton(onClick = { pickDist = false; distQuery = "" }) { Text("CLOSE") } })

    if(pickBrand) {
        val hisBrands = if(dist.isBlank()) emptyList() else brandsForDistributor(ctx, dist)
        val offered = if(hisBrands.isEmpty()) brands else brands.filter { b -> hisBrands.any { it.equals(b, true) } }
        AlertDialog(
            onDismissRequest = { pickBrand = false },
            title = { Text("Brand") },
            text = { Column {
                if(dist.isBlank()) {
                    Text("Choose the distributor first - his brands are what you may receive.", fontSize = 12.sp, color = Color(0xFFB26A00))
                } else if(hisBrands.isEmpty()) {
                    Text("Nothing set for " + dist + " yet, so every brand is offered. Set his coverage under Stock \u2192 MASTER \u2192 SUPPLIES.", fontSize = 12.sp, color = Color(0xFFB26A00))
                } else {
                    Text("What " + dist + " supplies", fontSize = 12.sp, color = Color(0xFF2E7D32))
                }
                OutlinedTextField(brandQuery, {brandQuery=it}, label={Text("Search")}, modifier=Modifier.fillMaxWidth(),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search))
                Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 340.dp)) {
                    offered.filter { brandQuery.isBlank() || it.contains(brandQuery.trim(), true) }.forEach { b ->
                        Text(b, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { brand = b; pickBrand = false; brandQuery = "" }.padding(vertical = 6.dp))
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { pickBrand = false; brandQuery = "" }) { Text("CLOSE") } })
    }

    if(newSkuFor != null) AlertDialog(
        onDismissRequest = { newSkuFor = null },
        title = { Text("New SKU - create it here") },
        text = { Column {
            Text("SKU  " + (newSkuFor ?: ""), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("Brand: " + brand, fontSize = 12.sp, color = Color.Gray)
            OutlinedTextField(nsModel, {nsModel=it}, label={Text("Model, e.g. GALAXY F56 5G 8/128")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            // pick one that already exists instead of retyping it
            val existing = loadModels(ctx).filter {
                it.brand.equals(brand, true) && (nsModel.isBlank() || it.name.contains(nsModel.trim(), true))
            }.take(6)
            if(existing.isNotEmpty()) {
                Text("Or pick an existing model", fontSize = 11.sp, color = Color.Gray)
                Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 110.dp)) {
                    existing.forEach { m ->
                        Text(m.name, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().clickable { nsModel = m.name; nsCategory = m.category }.padding(vertical = 3.dp))
                    }
                }
            }
            AutoSuggestField(
                label = variantLabel(nsCategory),
                value = nsVariant,
                onValueChange = { nsVariant = it },
                options = if(nsModel.isBlank()) emptyList()
                    else loadSkus(ctx).filter { it.model.equals(nsModel.trim(), true) }.map { it.variant }
                        .filter { it.isNotBlank() }.distinct().sorted(),
                onPick = { nsVariant = it },
                modifier = Modifier.fillMaxWidth(),
                allowNew = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PickerField("Category", nsCategory, loadCategories(ctx), { nsCategory = it }, Modifier.weight(1f))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(nsGst, {nsGst=it}, label={Text("GST %")}, modifier=Modifier.weight(0.6f), singleLine = true)
            }
            OutlinedTextField(nsMrp, {nsMrp=it}, label={Text("MRP - the shelf price on the box")}, modifier=Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(nsHsn, {nsHsn=it}, label={Text("HSN")}, modifier=Modifier.fillMaxWidth(), singleLine = true)
            Text("Saving creates the model if it is new, and adds the line to this challan.", fontSize = 11.sp, color = Color(0xFF2E7D32))
        } },
        confirmButton = { TextButton(onClick = {
            val sku = newSkuFor ?: return@TextButton
            if(nsModel.isBlank()) { Toast.makeText(ctx, "The model name is needed", Toast.LENGTH_SHORT).show(); return@TextButton }
            val units = lUnits.toIntOrNull() ?: 1
            val price = lPrice.toDoubleOrNull() ?: 0.0
            scope.launch {
                val err = withContext(Dispatchers.IO) {
                    saveSku(ctx, SkuInfo(sku.trim(), brand, nsCategory, nsModel, nsVariant.trim(), nsHsn,
                        nsGst.toDoubleOrNull() ?: 18.0, nsMrp.toDoubleOrNull() ?: 0.0, identTypeFor(nsCategory)))
                }
                if(err != null) { Toast.makeText(ctx, "Could not save: " + err, Toast.LENGTH_LONG).show(); return@launch }
                // straight onto the challan, no second trip
                if(price > 0.0) {
                    lines = lines + GrnLine(sku.trim(), nsModel, "", nsCategory, nsHsn,
                        nsGst.toDoubleOrNull() ?: 18.0, units, price, identTypeFor(nsCategory))
                    lSku = ""; lModel = ""; lUnits = "1"; lPrice = ""
                } else {
                    lSku = sku.trim(); lModel = nsModel; lHsn = nsHsn; lGst = nsGst
                }
                newSkuFor = null
                Toast.makeText(ctx, "Model and SKU saved" + (if(price > 0.0) ", line added" else ""), Toast.LENGTH_SHORT).show()
            }
        }) { Text("SAVE AND ADD") } },
        dismissButton = { TextButton(onClick = { newSkuFor = null }) { Text("CANCEL") } }
    )

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("NEW RECEIPT", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onDone() }) { Text("BACK") }
        }
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Button(onClick = { pickDist = true }, modifier = Modifier.fillMaxWidth()) { Text(if(dist.isBlank()) "CHOOSE DISTRIBUTOR" else dist) }
            Button(onClick = { pickBrand = true }, modifier = Modifier.fillMaxWidth()) { Text(if(brand.isBlank()) "CHOOSE BRAND" else brand) }
            Row {
                OutlinedTextField(no, {no=it}, label={Text("Challan no")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(docType, {docType=it}, label={Text("Challan / Invoice")}, modifier=Modifier.weight(1f))
            }
            OutlinedTextField(paper, {paper=it}, label={Text("Amount on the paper")}, modifier=Modifier.fillMaxWidth(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
        }}

        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Add a line", fontWeight = FontWeight.Bold)
            // Model first: a model owns its SKUs, and the list comes from Stock Master as you type
            // with no brand chosen, search across everything rather than showing nothing
            val brandModels = loadModels(ctx)
                .let { all -> if(brand.isBlank()) all else all.filter { it.brand.equals(brand, true) } }
                .map { it.name }.distinct().sorted()
            AutoSuggestField(
                label = "Model",
                value = lModel,
                onValueChange = { v ->
                    // a variant and a SKU belong to one model, so a new model starts clean
                    if(v.trim() != lModel.trim()) { lVariant = ""; lSku = ""; lHsn = "" }
                    lModel = v
                },
                options = brandModels,
                onPick = { picked ->
                    lModel = picked
                    val m = loadModels(ctx).firstOrNull { it.name.equals(picked, true) }
                    if(m != null) {
                        nsCategory = m.category
                        if(brand.isBlank()) brand = m.brand
                    }
                    val variants = loadSkus(ctx).filter { it.model.equals(picked, true) }
                        .map { it.variant }.filter { it.isNotBlank() }.distinct()
                    lVariant = if(variants.size == 1) variants.first() else ""
                    val skus = loadSkus(ctx).filter { it.model.equals(picked, true) &&
                        (lVariant.isBlank() || it.variant.equals(lVariant, true)) }
                    lSku = if(skus.size == 1) skus.first().sku else ""
                },
                modifier = Modifier.fillMaxWidth(),
                allowNew = true,
                noteOf = { m -> val n = loadSkus(ctx).count { it.model.equals(m, true) }
                    if(n == 1) "1 SKU" else n.toString() + " SKUs" })
            val modelVariants = if(lModel.isBlank()) emptyList()
                else loadSkus(ctx).filter { it.model.equals(lModel.trim(), true) }.map { it.variant }.filter { it.isNotBlank() }.distinct().sorted()
            val pickedCat = loadSkus(ctx).firstOrNull { it.model.equals(lModel.trim(), true) }?.category ?: "Mobile"
            AutoSuggestField(
                label = if(lModel.isBlank()) "Variant - choose the model first" else variantLabel(pickedCat),
                value = lVariant,
                onValueChange = { lVariant = it },
                options = modelVariants,
                onPick = { picked ->
                    lVariant = picked
                    val skus = loadSkus(ctx).filter { it.model.equals(lModel.trim(), true) && it.variant.equals(picked, true) }
                    lSku = if(skus.size == 1) skus.first().sku else ""
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = lModel.isNotBlank(),
                allowNew = true)
            val modelSkus = loadSkus(ctx)
                .filter { lModel.isBlank() || it.model.equals(lModel.trim(), true) }
                .filter { lVariant.isBlank() || it.variant.equals(lVariant.trim(), true) }
                .map { it.sku }.sorted()
            AutoSuggestField(
                label = "SKU from the challan",
                value = lSku,
                onValueChange = { lSku = it },
                options = modelSkus,
                onPick = { picked ->
                    lSku = picked
                    val k = findSku(ctx, picked)
                    if(k != null) { lVariant = k.variant; lHsn = k.hsn; lGst = k.gstRate.toString() }
                },
                modifier = Modifier.fillMaxWidth(),
                allowNew = true)
            val known = findSku(ctx, lSku)
            if(known != null) Text("= " + known.model + (if(known.variant.isBlank()) "" else "  \u00b7  " + known.variant) + "  \u00b7  " + known.category, fontSize = 12.sp, color = Color(0xFF2E7D32))
            else if(lSku.isNotBlank() && lModel.isNotBlank()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("New SKU - not in the master yet", fontSize = 12.sp, color = Color(0xFFB26A00), modifier = Modifier.weight(1f))
                TextButton(onClick = { newSkuFor = lSku.trim(); nsModel = lModel; nsCategory = "Mobile" }) { Text("CREATE IT", fontSize = 12.sp) }
            }
            Row {
                OutlinedTextField(lUnits, {lUnits=it}, label={Text("Units")}, modifier=Modifier.weight(0.6f), keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(lPrice, {lPrice=it}, label={Text("Price per unit")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            }
            Button(onClick = {
                val sku = lSku.trim(); val k = findSku(ctx, sku)
                val units = lUnits.toIntOrNull() ?: 0
                val price = lPrice.toDoubleOrNull() ?: 0.0
                if(sku.isNotBlank() && units > 0 && price > 0) {
                    val cat = k?.category ?: "Mobile"
                    lines = lines + GrnLine(sku, lModel.ifBlank { k?.model ?: sku }, lVariant.ifBlank { k?.variant ?: "" },
                        cat, lHsn.ifBlank { k?.hsn ?: "" }, k?.gstRate ?: (lGst.toDoubleOrNull() ?: 18.0),
                        units, price, identTypeFor(cat))
                    lSku = ""; lModel = ""; lVariant = ""; lUnits = "1"; lPrice = ""
                } else if(k == null) {
                    nsModel = lModel; nsVariant = lVariant
                    newSkuFor = sku
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("ADD LINE") }
        }}

        if(lines.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            lines.forEachIndexed { i, l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.model + (if(l.variant.isBlank()) "" else " " + l.variant) + "  \u00d7 " + l.units, fontSize = 13.sp, maxLines = 1)
                        Text(l.sku + "  \u00b7  " + identLabel(l.identType), fontSize = 11.sp, color = Color(0xFF2E7D32))
                    }
                    Text("\u20b9" + fmt(l.units * l.price), fontSize = 13.sp)
                    TextButton(onClick = { lines = lines.filterIndexed { j, _ -> j != i } }) { Text("\u00d7", color = Color.Red) }
                }
            }
            Divider(Modifier.padding(vertical = 4.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Taxable", fontSize = 13.sp); Text("\u20b9" + fmt(taxable), fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("GST", fontSize = 13.sp); Text("\u20b9" + fmt(gstTotal), fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Total", fontWeight = FontWeight.Bold); Text("\u20b9" + fmt(total), fontWeight = FontWeight.Bold) }
            if(paperVal > 0.0) Text(
                if(abs(gap) < 1.0) "\u2713 matches the challan" else "paper \u20b9" + fmt(paperVal) + "  \u00b7  gap \u20b9" + fmt(gap),
                fontSize = 12.sp, color = if(abs(gap) < 1.0) Color(0xFF2E7D32) else Color.Red)
            Button(onClick = {
                if(dist.isBlank() || brand.isBlank() || no.isBlank()) {
                    Toast.makeText(ctx, "Distributor, brand and challan number are required", Toast.LENGTH_SHORT).show()
                } else if(grnExists(ctx, dist, brand, no)) {
                    Toast.makeText(ctx, "Challan " + no + " already received from " + dist + " for " + brand, Toast.LENGTH_LONG).show()
                } else {
                    saving = true
                    scope.launch {
                        val g = Grn(0, no.trim(), dist, brand, SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date()),
                            docType.trim(), paperVal, taxable, gstTotal, total,
                            dists.firstOrNull { it.name == dist }?.creditDays ?: 30, "PENDING")
                        val id = withContext(Dispatchers.IO) { saveGrn(ctx, g, lines) }
                        saving = false
                        if(id > 0) {
                            Toast.makeText(ctx, "GRN " + no + " saved - " + lines.sumOf { it.units } + " units received", Toast.LENGTH_LONG).show()
                            // straight into the serials, not back to the list
                            onSavedGrn(id)
                        } else Toast.makeText(ctx, "Could not save the receipt", Toast.LENGTH_LONG).show()
                    }
                }
            }, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text(if(saving) "SAVING..." else "SAVE RECEIPT") }
        }}
    }
}

@Composable
fun SerialScreen(grnId: Long, lineId: Long, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    val grn = remember(reload) { loadGrns(ctx).firstOrNull { it.id == grnId } }
    // every line of this challan that still needs serials, walked in order
    val pendingLines = remember(reload) {
        grnLines(ctx, grnId).filter { (_, l) ->
            needsIdent(l.identType) && unitsForGrn(ctx, grnId).any { it.status == "PENDING" && it.sku == l.sku }
        }
    }
    var idx by remember(reload) {
        mutableStateOf(pendingLines.indexOfFirst { it.first == lineId }.let { if(it < 0) 0 else it })
    }
    if(pendingLines.isEmpty()) {
        LaunchedEffect(Unit) {
            Toast.makeText(ctx, "All serials entered - stock posted", Toast.LENGTH_LONG).show()
            onDone()
        }
        return
    }
    val pair = pendingLines[idx.coerceIn(0, pendingLines.size - 1)]
    val currentLineId = pair.first
    val line = pair.second
    val ident = line.identType
    val pendingUnits = remember(currentLineId, reload) {
        unitsForGrn(ctx, grnId).filter { it.status == "PENDING" && it.sku == line.sku }
    }
    val needsTwo = ident == "SERIAL2"
    // one row per unit, reset whenever the line changes
    var rows by remember(currentLineId, reload) { mutableStateOf(List(pendingUnits.size) { "" to "" }) }
    var scanning by remember { mutableStateOf(-1) }
    val known = remember(reload) {
        val fromUnits = unitsForGrn(ctx, grnId).flatMap { listOf(it.serial1, it.serial2) }.filter { it.isNotBlank() }
        val fromStock = loadStock(ctx).flatMap { it.imeiList() }
        (fromUnits + fromStock).toSet()
    }
    fun valid(v: String): Boolean {
        val t = v.trim()
        if(t.isEmpty()) return false
        if(ident == "IMEI") return t.length == 15 && t.all { it.isDigit() }
        return t.length >= 5
    }
    fun statusOf(i: Int): String {
        val v = rows[i].first.trim()
        if(v.isEmpty()) return ""
        if(!valid(v)) return if(ident == "IMEI") v.length.toString() + " digits" else "too short"
        if(known.contains(v)) return "already in stock"
        if(rows.count { it.first.trim() == v } > 1) return "duplicate"
        return "ok"
    }
    val filled = rows.indices.count { i -> valid(rows[i].first.trim()) && statusOf(i) == "ok" }
    val totalUnits = pendingLines.sumOf { (_, l) -> unitsForGrn(ctx, grnId).count { it.status == "PENDING" && it.sku == l.sku } }
    val doneUnits = totalUnits - pendingUnits.size + filled

    fun fillRow(target: Int, value: String) {
        if(target in rows.indices && value.isNotBlank())
            rows = rows.toMutableList().also { it[target] = value.trim() to rows[target].second }
        scanning = -1
    }
    var scanOpen by remember { mutableStateOf(false) }
    var scanTarget by remember { mutableStateOf(0) }
    LaunchedEffect(scanning) {
        if(scanning >= 0) { scanTarget = scanning; scanOpen = true }
    }
    if(scanOpen) BarcodeScannerDialog(
        onValue = { v -> fillRow(scanTarget, v); scanOpen = false },
        onClose = { scanOpen = false; scanning = -1 })


    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("ENTER SERIALS", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onDone() }) { Text("BACK") }
        }
        Text((grn?.no ?: "") + "  \u00b7  " + (grn?.distributor ?: "") + (if((grn?.brand ?: "").isBlank()) "" else "  \u00b7  " + grn!!.brand),
            fontSize = 12.sp, color = Color.Gray)
        Text("Line " + (idx + 1) + " of " + pendingLines.size + "  \u00b7  " + doneUnits + " of " + totalUnits + " serials entered",
            fontSize = 12.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(line.model + (if(line.variant.isBlank()) "" else "  \u00b7  " + line.variant), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(line.sku + "  \u00b7  " + identLabel(ident) + "  \u00b7  " + pendingUnits.size + " unit(s)", fontSize = 12.sp, color = Color(0xFFB26A00))
        Spacer(Modifier.height(6.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { scanning = rows.indexOfFirst { it.first.isBlank() }.let { if(it < 0) 0 else it } },
                modifier = Modifier.weight(1f)) { Text("SCAN NEXT", fontSize = 13.sp) }
            Spacer(Modifier.width(6.dp))
            Text(filled.toString() + " of " + rows.size, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                color = if(filled == rows.size) Color(0xFF2E7D32) else Color(0xFFB26A00))
        }
        Spacer(Modifier.height(6.dp))

        Card(Modifier.padding(vertical = 4.dp)) { Column(Modifier.padding(6.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text("#", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(18.dp))
                Text(if(ident == "IMEI") "IMEI (15 digits)" else "SERIAL", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray,
                    modifier = Modifier.weight(1f))
                if(needsTwo) Text("OUTDOOR", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(90.dp))
                Text("", modifier = Modifier.width(26.dp))
            }
            Divider()
            rows.indices.forEach { i ->
                val st = statusOf(i)
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((i + 1).toString(), fontSize = 11.sp, color = Color.Gray, modifier = Modifier.width(18.dp))
                    OutlinedTextField(
                        rows[i].first,
                        { v ->
                            val parts = v.split("\n").map { it.trim() }.filter { it.isNotBlank() }
                            if(parts.size > 1) {
                                val next = rows.toMutableList()
                                parts.forEachIndexed { k, p -> if(i + k < next.size) next[i + k] = p to next[i + k].second }
                                rows = next
                            } else rows = rows.toMutableList().also { it[i] = v to rows[i].second }
                        },
                        modifier = Modifier.weight(1f).height(52.dp),
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = if(ident == "IMEI") KeyboardType.Number else KeyboardType.Text,
                            imeAction = ImeAction.Next, autoCorrect = false),
                        trailingIcon = { if(rows[i].first.isNotBlank())
                            TextButton(onClick = { scanning = i }, contentPadding = androidx.compose.foundation.layout.PaddingValues(2.dp)) { Text("\u25a3", fontSize = 14.sp) } })
                    if(needsTwo) {
                        Spacer(Modifier.width(4.dp))
                        OutlinedTextField(rows[i].second, { v -> rows = rows.toMutableList().also { it[i] = rows[i].first to v } },
                            modifier = Modifier.width(90.dp).height(52.dp), singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, autoCorrect = false))
                    }
                    Text(if(st == "ok") "\u2713" else if(st.isEmpty()) "" else "!",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if(st == "ok") Color(0xFF2E7D32) else if(st.isEmpty()) Color.Gray else Color.Red,
                        modifier = Modifier.width(26.dp))
                }
                if(st.isNotEmpty() && st != "ok")
                    Text("row " + (i + 1) + ": " + st, fontSize = 10.sp, color = Color.Red, modifier = Modifier.padding(start = 18.dp))
                Divider(color = Color(0x18000000))
            }
        }}

        val ready = rows.indices.filter { i -> valid(rows[i].first.trim()) && statusOf(i) == "ok" }
        Text("Duplicates, short numbers and serials already in stock are not saved.", fontSize = 11.sp, color = Color.Gray)
        Spacer(Modifier.height(4.dp))
        Button(onClick = {
            if(ready.isEmpty()) { Toast.makeText(ctx, "No valid serials to save", Toast.LENGTH_SHORT).show(); return@Button }
            scope.launch {
                val n = withContext(Dispatchers.IO) {
                    saveSerials(ctx, grnId, currentLineId, ready.map { i -> rows[i].first.trim() to rows[i].second.trim() })
                }
                if(n <= 0) { Toast.makeText(ctx, "Nothing saved", Toast.LENGTH_LONG).show(); return@launch }
                // next line of the same challan, without a trip back to the list
                val left = withContext(Dispatchers.IO) {
                    grnLines(ctx, grnId).filter { (_, l) ->
                        needsIdent(l.identType) && unitsForGrn(ctx, grnId).any { it.status == "PENDING" && it.sku == l.sku }
                    }
                }
                if(left.isEmpty()) {
                    Toast.makeText(ctx, n.toString() + " serials saved - all serials entered, stock posted", Toast.LENGTH_LONG).show()
                    onDone()
                } else {
                    Toast.makeText(ctx, n.toString() + " saved - next: " + left.first().second.model, Toast.LENGTH_SHORT).show()
                    idx = 0
                    reload++
                }
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = ready.isNotEmpty()) {
            Text(if(ready.size == rows.size) "SAVE " + rows.size + " AND CONTINUE" else "SAVE " + ready.size + " OF " + rows.size)
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
fun PurchaseScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val prefs = remember { ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE) }
    var dist by rememberSaveable { mutableStateOf("") }
    var invNo by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var pickDist by remember { mutableStateOf(false) }
    // one line being typed
    var lModel by rememberSaveable { mutableStateOf("") }
    var lBrand by rememberSaveable { mutableStateOf("") }
    var lCat by rememberSaveable { mutableStateOf("Mobile") }
    var lHsn by rememberSaveable { mutableStateOf("") }
    var lQty by rememberSaveable { mutableStateOf("1") }
    var lCost by rememberSaveable { mutableStateOf("") }
    var lGst by rememberSaveable { mutableStateOf("18") }
    var lSerials by rememberSaveable { mutableStateOf("") }
    var lines by remember { mutableStateOf(listOf<PurchaseLine>()) }
    var saving by remember { mutableStateOf(false) }
    val dists by produceState(initialValue = emptyList<Distributor>(), ctx) { value = withContext(Dispatchers.IO) { loadDistributors(ctx) } }
    var purchLoaded by remember { mutableStateOf(false) }
    val recent by produceState(initialValue = emptyList<Purchase>(), ctx) {
        value = withContext(Dispatchers.IO) { loadPurchases(ctx) }
        purchLoaded = true
    }

    if(pickDist) AlertDialog(
        onDismissRequest = { pickDist = false },
        title = { Text("Distributor") },
        text = { Column {
            if(dists.isEmpty()) Text("No distributors yet - add one under Stock -> MASTER DATA.", fontSize = 13.sp)
            dists.forEach { d ->
                Text(d.name, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { dist = d.name; pickDist = false }.padding(vertical = 6.dp))
            }
        } },
        confirmButton = { TextButton(onClick = { pickDist = false }) { Text("CLOSE") } }
    )

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("PURCHASE", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onDone() }) { Text("BACK") }
        }
        if(!purchLoaded) LoadingRow("Reading past purchases...")
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Button(onClick = { pickDist = true }, modifier = Modifier.fillMaxWidth()) {
                Text(if(dist.isBlank()) "CHOOSE DISTRIBUTOR" else dist)
            }
            OutlinedTextField(invNo, {invNo=it}, label={Text("Distributor invoice no")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(note, {note=it}, label={Text("Note (optional)")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
        }}

        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Add a line", fontWeight = FontWeight.Bold)
            OutlinedTextField(lModel, {lModel=it}, label={Text("Model")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Row {
                OutlinedTextField(lBrand, {lBrand=it}, label={Text("Brand")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(lCat, {lCat=it}, label={Text("Category")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            }
            Row {
                OutlinedTextField(lQty, {lQty=it}, label={Text("Qty")}, modifier=Modifier.weight(0.6f), keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(lCost, {lCost=it}, label={Text("Cost \u20b9 ex-GST")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(lGst, {lGst=it}, label={Text("GST %")}, modifier=Modifier.weight(0.6f), keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            }
            Row {
                OutlinedTextField(lHsn, {lHsn=it}, label={Text("HSN")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            }
            OutlinedTextField(lSerials, {lSerials=it}, label={Text("IMEI / serials - one per line")}, minLines=2, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Text("Serials override quantity: three serials means three units.", fontSize = 11.sp, color = Color.Gray)
            Button(onClick = {
                if(lModel.isNotBlank() && (lCost.toDoubleOrNull() ?: 0.0) > 0.0) {
                    val serialCount = lSerials.split("\n", ",", " ").map { it.trim() }.filter { it.isNotBlank() }.distinct().size
                    val qty = if(serialCount > 0) serialCount else (lQty.toIntOrNull() ?: 1)
                    lines = lines + PurchaseLine(lModel.trim(), lBrand.trim().uppercase(), lCat.trim(), lHsn.trim(), qty,
                        lCost.toDoubleOrNull() ?: 0.0, lGst.toDoubleOrNull() ?: 18.0, lSerials.trim())
                    lModel=""; lCost=""; lSerials=""; lQty="1"
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("ADD LINE") }
        }}

        if(lines.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Lines (" + lines.size + ")", fontWeight = FontWeight.Bold)
            lines.forEachIndexed { i, l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.model + "  \u00d7 " + l.qty, fontSize = 13.sp, maxLines = 1)
                        Text(l.brand + " \u00b7 " + l.category + " \u00b7 \u20b9" + fmt(l.cost) + " + " + fmt(l.gstRate) + "%", fontSize = 11.sp, color = Color.Gray, maxLines = 1)
                    }
                    Text("\u20b9" + fmt(l.qty * l.cost * (1 + l.gstRate / 100.0)), fontSize = 13.sp)
                    TextButton(onClick = { lines = lines.filterIndexed { j, _ -> j != i } }) { Text("\u00d7", color = Color.Red) }
                }
            }
            Divider(Modifier.padding(vertical = 4.dp))
            val taxable = purchaseTaxable(lines)
            val gst = purchaseGst(lines)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Taxable", fontSize = 13.sp); Text("\u20b9" + fmt(taxable), fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("GST (input credit)", fontSize = 13.sp); Text("\u20b9" + fmt(gst), fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Invoice total", fontWeight = FontWeight.Bold); Text("\u20b9" + fmt(taxable + gst), fontWeight = FontWeight.Bold) }
            Button(onClick = {
                if(dist.isBlank()) {
                    Toast.makeText(ctx, "Choose the distributor first", Toast.LENGTH_SHORT).show()
                } else {
                    saving = true
                    scope.launch {
                        val p = Purchase(System.currentTimeMillis(), dist, invNo.trim(), SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date()),
                            taxable, gst, taxable + gst, dists.firstOrNull { it.name == dist }?.creditDays ?: 0, note.trim(), lines)
                        val ok = withContext(Dispatchers.IO) { savePurchase(ctx, p) }
                        saving = false
                        if(ok) {
                            Toast.makeText(ctx, "Purchase saved, " + lines.sumOf { it.qty } + " units added to stock", Toast.LENGTH_LONG).show()
                            onDone()
                        } else {
                            Toast.makeText(ctx, "Could not save the purchase", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text(if(saving) "SAVING..." else "SAVE PURCHASE") }
        }}

        if(recent.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(10.dp)) {
            Text("Recent purchases", fontWeight = FontWeight.Bold)
            recent.take(10).forEach { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(p.distributor + "  \u00b7  " + p.invoiceNo, fontSize = 13.sp, maxLines = 1)
                        Text(p.date + (if(p.creditDays > 0) "  \u00b7  " + p.creditDays + " days credit" else ""), fontSize = 11.sp, color = Color.Gray)
                    }
                    Text("\u20b9" + fmt(p.total), fontSize = 13.sp)
                }
            }
        }}
    }
}

@Composable fun StockScreen() {
    var showPurchase by rememberSaveable { mutableStateOf(false) }
    var showAudit by rememberSaveable { mutableStateOf(false) }
    var showGrn by rememberSaveable { mutableStateOf(false) }
    var showMaster by rememberSaveable { mutableStateOf(false) }
    if(showPurchase) { PurchaseScreen { showPurchase = false }; return }
    if(showAudit) { StockAuditScreen { showAudit = false }; return }
    if(showGrn) { GrnScreen { showGrn = false }; return }
    if(showMaster) { StockMasterScreen { showMaster = false }; return }
    val focusManager = LocalFocusManager.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    val (stock, loadingStock) = loadState(emptyList<StockEntry>(), reload) { withContext(Dispatchers.IO) { loadStock(ctx) } }
    var model by rememberSaveable { mutableStateOf("") }; var imei by rememberSaveable { mutableStateOf("") }
    var hsn by rememberSaveable { mutableStateOf("") }; var cost by rememberSaveable { mutableStateOf("") }
    var mrp by rememberSaveable { mutableStateOf("") }; var qty by rememberSaveable { mutableStateOf("1") }
    var supplier by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    var newBrand by rememberSaveable { mutableStateOf("") }
    var newCat by rememberSaveable { mutableStateOf("") }
    var newDist by rememberSaveable { mutableStateOf("") }
    var newDistLimit by rememberSaveable { mutableStateOf("") }
    var cls by rememberSaveable { mutableStateOf("Mobile") }
    var stockQuery by rememberSaveable { mutableStateOf("") }
    var brandFilter by rememberSaveable { mutableStateOf("") }
    var matrixMode by rememberSaveable { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var adjustFor by remember { mutableStateOf<StockEntry?>(null) }
    var adjustNote by remember { mutableStateOf("") }
    var stockScanOpen by remember { mutableStateOf(false) }
    fun startStockScan() { stockScanOpen = true }
    if(stockScanOpen) BarcodeScannerDialog(
        onValue = { v -> imei = if(imei.isBlank()) v else imei.trimEnd() + "\n" + v; stockScanOpen = false },
        onClose = { stockScanOpen = false })
    if(adjustFor != null) {
        val e = adjustFor!!
        AlertDialog(
            onDismissRequest = { adjustFor = null; adjustNote = "" },
            title = { Text("Adjust stock") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 360.dp)) {
                Text(e.model, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if(e.imeiLabel().isNotBlank()) Text(e.imeiLabel(), fontSize = 12.sp, color = Color.Gray, maxLines = 2)
                Text("On hand " + e.qty + "  \u00b7  cost \u20b9" + inr(e.cost), fontSize = 12.sp, color = Color.Gray)
                Spacer(Modifier.height(8.dp))
                Text("Why is the count changing?", fontSize = 12.sp, color = Color.Gray)
                listOf("Damage", "Count error", "Returned to distributor", "Sample / demo", "Other").forEach { r ->
                    OutlinedButton(onClick = { adjustNote = r }, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(adjustNote == r) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(r, fontSize = 12.sp, color = if(adjustNote == r) Color.White else Color.Black)
                    }
                }
                Text("Every adjustment is recorded with the reason and who did it.", fontSize = 11.sp, color = Color(0xFF2E7D32))
            } },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        if(adjustNote.isBlank()) { Toast.makeText(ctx, "Pick a reason first", Toast.LENGTH_SHORT).show(); return@TextButton }
                        scope.launch {
                            val err = withContext(Dispatchers.IO) { adjustStock(ctx, e, -1, adjustNote) }
                            adjustFor = null
                            Toast.makeText(ctx, err ?: "-1 unit \u00b7 " + adjustNote, Toast.LENGTH_SHORT).show()
                            reload++
                        }
                    }) { Text("-1", color = Color.Red, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = {
                        if(adjustNote.isBlank()) { Toast.makeText(ctx, "Pick a reason first", Toast.LENGTH_SHORT).show(); return@TextButton }
                        scope.launch {
                            val err = withContext(Dispatchers.IO) { adjustStock(ctx, e, +1, adjustNote) }
                            adjustFor = null
                            Toast.makeText(ctx, err ?: "+1 unit \u00b7 " + adjustNote, Toast.LENGTH_SHORT).show()
                            reload++
                        }
                    }) { Text("+1", fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = { TextButton(onClick = { adjustFor = null; adjustNote = "" }) { Text("CANCEL") } })
    }
    val totalUnits = stock.sumOf { it.qty }
    val totalValue = stock.sumOf { it.cost * it.qty }
    val lowCount = stock.count { it.qty <= 1 }
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Text("STOCK", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Button(onClick = { showGrn = true }, modifier = Modifier.weight(1f)) {
                Text("RECEIVED", fontSize = 13.sp, maxLines = 1)
            }
            Spacer(Modifier.width(5.dp))
            OutlinedButton(onClick = { showAudit = true }, modifier = Modifier.weight(1f)) {
                Text("AUDIT", fontSize = 13.sp, maxLines = 1)
            }
            Spacer(Modifier.width(5.dp))
            OutlinedButton(onClick = { showMaster = true }, modifier = Modifier.weight(1f)) {
                Text("MASTER", fontSize = 13.sp, maxLines = 1)
            }
        }
        if(loadingStock) LoadingRow("Reading stock...")
        Card(Modifier.padding(vertical = 10.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Stock in hand", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Models"); Text("${stock.size}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Units in hand"); Text("$totalUnits") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Cost value (what you paid)"); Text("\u20b9${fmt(totalValue)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Taxable value (ex-GST)"); Text("\u20b9${fmt(totalValue)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("MRP value (shelf price)"); Text("\u20b9${fmt(stock.sumOf { it.mrp * it.qty })}") }
            if(lowCount > 0) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Low stock (1 or less)", color = Color.Red); Text("$lowCount", color = Color.Red) }
            val awaiting = pendingIdentCount(ctx)
            if(awaiting > 0) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Awaiting serials", color = Color(0xFFB26A00)); Text("$awaiting units", color = Color(0xFFB26A00)) }
            Divider(Modifier.padding(vertical = 5.dp))
            Text("Brand wise", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val byBrand = stock.groupBy { if(it.brand.isBlank()) "UNBRANDED" else it.brand }
            byBrand.entries.sortedByDescending { e -> e.value.sumOf { it.cost * it.qty } }.take(12).forEach { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), Arrangement.SpaceBetween) {
                    Text(e.key + "  (" + e.value.sumOf { it.qty } + ")", fontSize = 12.sp)
                    Text("\u20b9" + fmt(e.value.sumOf { it.cost * it.qty }), fontSize = 12.sp)
                }
            }
            Divider(Modifier.padding(vertical = 5.dp))
            Text("Stock ageing \u2014 days since received", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("How long each unit has sat on your shelf. This is not the distributor's credit period.",
                fontSize = 10.sp, color = Color.Gray)
            val today = System.currentTimeMillis()
            val ageOf = { e: StockEntry -> try { (today - SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).parse(e.addedOn)!!.time) / 86400000L } catch(ex: Exception) { 0L } }
            val buckets = listOf("0-30" to (0L..30L), "31-60" to (31L..60L), "61-90" to (61L..90L), "90+" to (91L..100000L))
            buckets.forEach { (label, range) ->
                val inBucket = stock.filter { ageOf(it) in range }
                if(inBucket.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), Arrangement.SpaceBetween) {
                    Text(label + " days in shop  (" + inBucket.sumOf { it.qty } + " units)", fontSize = 12.sp)
                    Text("\u20b9" + fmt(inBucket.sumOf { it.cost * it.qty }), fontSize = 12.sp, color = if(label == "90+") Color.Red else Color.Unspecified)
                }
            }
        }}
        OutlinedTextField(stockQuery, { stockQuery = it }, label = { Text("Search model, SKU or IMEI") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        // a shop thinks in brands first: one brand at a time is six rows, not twenty-five
        val brandTotals = remember(stock) {
            stock.groupBy { if(it.brand.isBlank()) "OTHER" else it.brand.uppercase() }
                .mapValues { (_, l) -> l.sumOf { it.qty } to l.sumOf { e -> e.cost * e.qty } }
                .toList().sortedByDescending { it.second.second }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
            OutlinedButton(onClick = { brandFilter = "" }, modifier = Modifier.padding(end = 6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = if(brandFilter.isBlank()) Color(0xFF2E7D32) else Color.Transparent)) {
                Text("ALL " + stock.sumOf { it.qty }, fontSize = 11.sp, color = if(brandFilter.isBlank()) Color.White else Color.Black)
            }
            brandTotals.forEach { (b, totals) ->
                val on = brandFilter == b
                OutlinedButton(onClick = { brandFilter = if(on) "" else b }, modifier = Modifier.padding(end = 6.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if(on) Color(0xFF2E7D32) else Color.Transparent)) {
                    Text(b + " " + totals.first, fontSize = 11.sp, maxLines = 1, color = if(on) Color.White else Color.Black)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(if(brandFilter.isBlank()) "Brand matrix" else "Variant matrix", fontSize = 11.sp, color = Color.Gray)
            TextButton(onClick = { matrixMode = !matrixMode }) { Text(if(matrixMode) "SHOW LIST" else "SHOW MATRIX", fontSize = 11.sp) }
        }
        if(matrixMode && brandFilter.isBlank()) {
            // rows are brands, columns are categories: the shape of the whole shop on one screen,
            // which is the question "what do I actually have" that a list answers badly.
            val catOf: (StockEntry) -> String = { if(it.cls.isBlank()) "OTHER" else it.cls.uppercase() }
            val brandOf: (StockEntry) -> String = { if(it.brand.isBlank()) "OTHER" else it.brand.uppercase() }
            val cats = stock.groupBy(catOf).map { (c, l) -> c to l.sumOf { it.qty } }
                .sortedByDescending { it.second }
            val top = cats.take(4).map { it.first }
            val rest = cats.drop(4).map { it.first }.toSet()
            val rowsM = stock.groupBy(brandOf).map { (b, l) -> Triple(b, l, l.sumOf { it.qty }) }
                .sortedByDescending { it.third }
            val short: (String) -> String = { c ->
                when(c) {
                    "MOBILE" -> "Mob"
                    "NECKBAND" -> "Neck"
                    "CHARGER" -> "Chg"
                    "ACCESSORIES" -> "Acc"
                    "POWER BANK" -> "Pwr"
                    "WATCH" -> "Wch"
                    "KEYPAD MOBILE" -> "Key"
                    else -> c.take(4)
                }
            }
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text("BRAND", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1.8f))
                    top.forEach { c -> Text(short(c), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1f)) }
                    if(rest.isNotEmpty()) Text("Oth", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1f))
                    Text("ALL", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1f))
                }
                Divider()
                rowsM.forEach { r ->
                    val b = r.first; val l = r.second; val tot = r.third
                    Row(Modifier.fillMaxWidth().clickable { brandFilter = b; matrixMode = false }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(b, fontSize = 10.sp, modifier = Modifier.weight(1.8f), maxLines = 1)
                        top.forEach { c ->
                            val n = l.filter { catOf(it) == c }.sumOf { it.qty }
                            Text(if(n == 0) "\u2013" else n.toString(), fontSize = 10.sp,
                                color = if(n == 0) Color.Gray else Color(0xFF1A1A1A), modifier = Modifier.weight(1f))
                        }
                        if(rest.isNotEmpty()) {
                            val n = l.filter { catOf(it) in rest }.sumOf { it.qty }
                            Text(if(n == 0) "\u2013" else n.toString(), fontSize = 10.sp,
                                color = if(n == 0) Color.Gray else Color(0xFF1A1A1A), modifier = Modifier.weight(1f))
                        }
                        Text(tot.toString(), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    Divider(color = Color(0x14000000))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("TOTAL", fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.8f))
                    top.forEach { c ->
                        Text(stock.filter { catOf(it) == c }.sumOf { it.qty }.toString(), fontSize = 10.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    if(rest.isNotEmpty()) Text(stock.filter { catOf(it) in rest }.sumOf { it.qty }.toString(),
                        fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(stock.sumOf { it.qty }.toString(), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                Text("Tap a brand to open its models and variants.", fontSize = 9.sp, color = Color.Gray,
                    modifier = Modifier.padding(top = 3.dp))
            }
        }
        if(brandFilter.isNotBlank() && matrixMode) {
            // rows are models, columns are variants, cells are units - the shape of a price list
            val inBrand = stock.filter { (if(it.brand.isBlank()) "OTHER" else it.brand.uppercase()) == brandFilter }
            val variants = inBrand.map { it.variant.ifBlank { "std" } }.distinct().sorted()
            val models = inBrand.map { it.model.trim().uppercase() }.distinct().sorted()
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth()) {
                    Text("MODEL", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(130.dp))
                    variants.forEach { v -> Text(v, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(54.dp)) }
                    Text("TOTAL", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.width(50.dp))
                }
                Divider()
                models.forEach { m ->
                    val rowItems = inBrand.filter { it.model.trim().uppercase() == m }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(m, fontSize = 11.sp, modifier = Modifier.width(130.dp), maxLines = 1)
                        variants.forEach { v ->
                            val n = rowItems.filter { it.variant.ifBlank { "std" } == v }.sumOf { it.qty }
                            Text(if(n == 0) "–" else n.toString(), fontSize = 11.sp,
                                color = if(n == 0) Color.Gray else if(n <= 1) Color.Red else Color(0xFF1A1A1A),
                                modifier = Modifier.width(54.dp))
                        }
                        Text(rowItems.sumOf { it.qty }.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(50.dp))
                    }
                    Divider(color = Color(0x14000000))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text("TOTAL", fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(130.dp))
                    variants.forEach { v ->
                        Text(inBrand.filter { it.variant.ifBlank { "std" } == v }.sumOf { it.qty }.toString(),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(54.dp))
                    }
                    Text(inBrand.sumOf { it.qty }.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(50.dp))
                }
            }
        }
        // one row per model: ten units of the same phone are one thing, not ten
        val groups = stock
            .filter { e -> (brandFilter.isBlank() || (if(e.brand.isBlank()) "OTHER" else e.brand.uppercase()) == brandFilter) }
            .filter { e -> stockQuery.isBlank() ||
                e.model.contains(stockQuery.trim(), true) ||
                e.brand.contains(stockQuery.trim(), true) ||
                e.imeiList().any { it.contains(stockQuery.trim(), true) } }
            .groupBy { (if(it.brand.isBlank()) "" else it.brand + " \u00b7 ") + it.model.trim().uppercase() +
                (if(it.variant.isBlank()) "" else " \u00b7 " + it.variant.trim().uppercase()) }
            .toList().sortedBy { it.first.lowercase() }
        if(stockQuery.isNotBlank()) Text(groups.size.toString() + " model(s) match", fontSize = 12.sp, color = Color.Gray)
        groups.forEach { pair ->
            val key = pair.first
            val items = pair.second
            val qty = items.sumOf { it.qty }
            val value = items.sumOf { it.cost * it.qty }
            val open = expanded.contains(key)
            val first = items.first()
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth().clickable { expanded = if(open) expanded - key else expanded + key },
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(first.model + (if(first.variant.isBlank()) "" else "  \u00b7  " + first.variant) +
                             (if(first.cls.isBlank()) "" else "  \u00b7  " + first.cls), fontWeight = FontWeight.Bold, maxLines = 2)
                        Text((if(first.brand.isBlank()) "" else first.brand + "  \u00b7  ") +
                             items.size.toString() + (if(items.size == 1) " entry" else " entries") +
                             "  \u00b7  cost \u20b9" + inr(first.cost) + "  \u00b7  value \u20b9" + inr(value),
                            fontSize = 12.sp, color = Color.Gray, maxLines = 2)
                    }
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(64.dp)) {
                        Text("Qty " + qty, color = if(qty <= 1) Color.Red else Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                        Text(if(open) "\u25b2" else "\u25bc show", fontSize = 11.sp, color = Color.Gray)
                    }
                }
                if(open) {
                    items.sortedBy { it.addedOn }.forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                if(e.imeiLabel().isNotBlank()) Text(e.imeiLabel(), fontSize = 12.sp, maxLines = 3)
                                Text("in since " + e.addedOn + (if(e.supplier.isBlank()) "" else "  \u00b7  " + e.supplier), fontSize = 11.sp, color = Color.Gray, maxLines = 1)
                            }
                            Text("\u00d7" + e.qty, fontSize = 12.sp)
                            TextButton(onClick = { adjustFor = e; adjustNote = "" }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                                Text("ADJUST", fontSize = 11.sp)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { saveStock(ctx, loadStock(ctx).filter { it.id != e.id }) }
                                    reload++
                                }
                            }) { Icon(Icons.Default.Delete, "Del", tint = Color.Red) }
                        }
                    }
                }
            }
            Divider()
        }
        Spacer(Modifier.height(50.dp))
    }
}
// A plain bar chart, drawn with boxes: no library, no layout surprises.
@Composable
fun BarChart(data: List<Pair<String, Double>>, barColor: Color = Color(0xFF2E7D32)) {
    if(data.isEmpty()) return
    val max = data.maxOfOrNull { it.second } ?: 0.0
    Row(Modifier.fillMaxWidth().height(130.dp), verticalAlignment = Alignment.Bottom) {
        data.forEach { (label, value) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if(value <= 0.0) "" else compactAmount(value), fontSize = 9.sp, maxLines = 1)
                val h = if(max <= 0.0) 2.dp else (value / max * 90.0).coerceAtLeast(2.0).dp
                Box(Modifier.width(18.dp).height(h).background(barColor))
                Spacer(Modifier.height(2.dp))
                Text(label, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}
fun compactAmount(v: Double): String = when {
    v >= 10000000 -> String.format("%.1fCr", v / 10000000)
    v >= 100000 -> String.format("%.1fL", v / 100000)
    v >= 1000 -> String.format("%.0fk", v / 1000)
    else -> String.format("%.0f", v)
}
// Sales for the last n months, oldest first, for the trend chart.
fun monthlySales(ctx: Context, months: Int): List<Pair<String, Double>> {
    val out = mutableListOf<Pair<String, Double>>()
    try {
        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_MONTH, 1)
        for(i in months - 1 downTo 0) {
            val c = cal.clone() as Calendar
            c.add(Calendar.MONTH, -i)
            c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            val start = c.timeInMillis
            c.add(Calendar.MONTH, 1)
            val end = c.timeInMillis
            var sum = 0.0
            db(ctx).readableDatabase.rawQuery("SELECT total FROM bills WHERE quote=0 AND cancelled=0 AND ms>=? AND ms<?",
                arrayOf(start.toString(), end.toString())).use { cur -> while(cur.moveToNext()) sum += cur.getDouble(0) }
            out.add(SimpleDateFormat("MMM", Locale.ENGLISH).format(Date(start)) to sum)
        }
    } catch(e: Exception) { }
    return out
}

@Composable fun GSTReportScreen() {
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var offset by rememberSaveable { mutableStateOf(0) }
    var reload by remember { mutableStateOf(0) }

    val (invoices, loadingInvoices) = loadState(emptyList<InvoiceRec>(), reload) { withContext(Dispatchers.IO) { loadInvoices(ctx) } }
    val (expenses, _) = loadState(emptyList<Expense>(), reload) { withContext(Dispatchers.IO) { loadExpenses(ctx) } }
    var expNote by rememberSaveable { mutableStateOf("") }
    var expAmount by rememberSaveable { mutableStateOf("") }
    val (startMs, endMs) = monthRange(offset)
    fun writeWorkbook(uri: android.net.Uri?) {
        pickerInFlight = false
        if(uri == null) return
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(exportWorkbook(ctx)) }
            Toast.makeText(ctx, "Workbook exported", Toast.LENGTH_LONG).show()
        } catch(e: Exception) { Toast.makeText(ctx, "Export failed: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show() }
    }
    fun writeRegister(uri: android.net.Uri?) {
        pickerInFlight = false
        if(uri == null) return
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(buildRegisterXlsx(ctx, startMs, endMs)) }
            Toast.makeText(ctx, "Installation register exported", Toast.LENGTH_LONG).show()
        } catch(e: Exception) { Toast.makeText(ctx, "Export failed: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show() }
    }
    fun writeCsv(uri: android.net.Uri?) {
        pickerInFlight = false
        if(uri == null) return
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(exportCsvBills(ctx, startMs, endMs).toByteArray()) }
            Toast.makeText(ctx, "CSV exported", Toast.LENGTH_LONG).show()
        } catch(e: Exception) { Toast.makeText(ctx, "Export failed: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show() }
    }
    val monthInv = invoices.filter { it.whenMs in startMs until endMs }.sortedBy { it.whenMs }
    val monthExp = expenses.filter { it.ms in startMs until endMs }
    val grossSales = monthInv.sumOf { it.total }
    val taxable = monthInv.sumOf { it.taxable }
    val cgst = monthInv.sumOf { it.cgst }
    val sgst = monthInv.sumOf { it.sgst }
    val igst = monthInv.sumOf { it.igst }
    val totalTax = monthInv.sumOf { it.tax }
    val profit = monthInv.sumOf { it.profit }
    val expenseTotal = monthExp.sumOf { it.amount }
    val b2b = monthInv.filter { it.buyerGst.isNotBlank() }
    val b2c = monthInv.filter { it.buyerGst.isBlank() }
    val rateBuckets = mutableMapOf<Double, Pair<Double, Double>>()
    monthInv.forEach { rec -> rec.rates.forEach { (r, v) ->
        val prev = rateBuckets[r] ?: (0.0 to 0.0)
        rateBuckets[r] = (prev.first + v.first) to (prev.second + v.second)
    } }
    val dayTotals = monthInv.groupBy { SimpleDateFormat("dd", Locale.ENGLISH).format(Date(it.whenMs)) }.toSortedMap()

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Text("REPORTS", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if(loadingInvoices) LoadingRow("Reading bills...")
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { offset -= 1 }) { Text("\u2039  Prev") }
            Text(monthLabel(offset), fontWeight = FontWeight.Bold)
            TextButton(enabled = offset < 0, onClick = { offset += 1 }) { Text("Next  \u203a") }
        }
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Month summary", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Bills"); Text("${monthInv.size}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Sales (incl. tax)"); Text("\u20b9${fmt(grossSales)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Taxable value"); Text("\u20b9${fmt(taxable)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("CGST"); Text("\u20b9${fmt(cgst)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("SGST"); Text("\u20b9${fmt(sgst)}") }
            if(igst > 0.004) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("IGST"); Text("\u20b9${fmt(igst)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Total tax", fontWeight = FontWeight.Bold); Text("\u20b9${fmt(totalTax)}", fontWeight = FontWeight.Bold) }
        }}
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("B2B / B2C", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("B2B (buyer GSTIN)"); Text("${b2b.size} bills  \u20b9${fmt(b2b.sumOf { it.total })}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("B2C"); Text("${b2c.size} bills  \u20b9${fmt(b2c.sumOf { it.total })}") }
        }}
        if(rateBuckets.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Rate-wise", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            rateBuckets.toSortedMap().forEach { (rate, v) ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("GST ${fmt(rate)}%")
                    Text("\u20b9${fmt(v.first)}  tax \u20b9${fmt(v.second)}")
                }
            }
        }}
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Profit & expenses", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Gross profit (taxable - cost)"); Text("\u20b9${fmt(profit)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Expenses"); Text("\u20b9${fmt(expenseTotal)}") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Net", fontWeight = FontWeight.Bold); Text("\u20b9${fmt(profit - expenseTotal)}", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(8.dp))
            Row { OutlinedTextField(expNote, {expNote=it}, label={Text("Expense note")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.width(5.dp)); OutlinedTextField(expAmount, {expAmount=it}, label={Text("\u20b9")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next), modifier=Modifier.width(90.dp), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })) }
            Button(onClick = {
                val amt = expAmount.toDoubleOrNull() ?: 0.0
                if(expNote.isNotBlank() && amt > 0.0) {
                    scope.launch {
                        withContext(Dispatchers.IO) { saveExpense(ctx, expNote.trim(), amt) }
                        expNote = ""; expAmount = ""; reload++
                    }
                }
            }, modifier = Modifier.fillMaxWidth().padding(top = 5.dp)) { Text("ADD EXPENSE") }
        }}
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Export", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            Text("XLSX carries everything: bills, lines, ledger, stock, expenses, settings. CSV carries this month's bills.", fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                pickerInFlight = true
                launchPicker(ctx, createDocIntent("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "PenKhata-export-" + SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).format(Date()) + ".xlsx"), MainActivity.RC_XLSX) { uri -> writeWorkbook(uri) }
            }, modifier = Modifier.fillMaxWidth()) { Text("EXPORT XLSX") }
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                pickerInFlight = true
                launchPicker(ctx, createDocIntent("text/csv", "PenKhata-bills-" + SimpleDateFormat("MMMyyyy", Locale.ENGLISH).format(Date(startMs)) + ".csv"), MainActivity.RC_CSV) { uri -> writeCsv(uri) }
            }, modifier = Modifier.fillMaxWidth()) { Text("EXPORT CSV (THIS MONTH)") }
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                pickerInFlight = true
                launchPicker(ctx, createDocIntent("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Installation-Register-" + SimpleDateFormat("MMMyyyy", Locale.ENGLISH).format(Date(startMs)) + ".xlsx"), MainActivity.RC_REGISTER) { uri -> writeRegister(uri) }
            }, modifier = Modifier.fillMaxWidth()) { Text("INSTALLATION REGISTER (XLSX)") }
        }}
        val trend by produceState(initialValue = emptyList<Pair<String, Double>>(), offset) {
            value = withContext(Dispatchers.IO) { monthlySales(ctx, 6) }
        }
        Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Sales trend \u00b7 last 6 months", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            BarChart(trend)
        }}
        val brandRows by produceState(initialValue = emptyList<Triple<String, Double, Double>>(), startMs, endMs) {
            value = withContext(Dispatchers.IO) { brandSales(ctx, startMs, endMs) }
        }
        if(brandRows.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Brand wise", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            brandRows.forEach { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.SpaceBetween) {
                    Text(b.first + "  (" + b.third.toInt() + " units)", fontSize = 12.sp)
                    Text("\u20b9" + fmt(b.second), fontSize = 12.sp)
                }
            }
            Divider(Modifier.padding(vertical = 4.dp))
            BarChart(brandRows.take(8).map { it.first.take(6) to it.second }, Color(0xFF1565C0))
        }}
        if(dayTotals.isNotEmpty()) Card(Modifier.padding(vertical = 5.dp)) { Column(Modifier.padding(16.dp)) {
            Text("Day book", fontWeight = FontWeight.Bold)
            Divider(Modifier.padding(vertical = 5.dp))
            dayTotals.forEach { (day, list) ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Day $day  (${list.size} bill${if(list.size == 1) "" else "s"})")
                    Text("\u20b9${fmt(list.sumOf { it.total })}")
                }
            }
        }}
        Spacer(Modifier.height(40.dp))
    }
}

@Composable fun FileHistoryScreen() {
    val focusManager = LocalFocusManager.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var showQuotes by rememberSaveable { mutableStateOf(false) }
    val (bills, loadingBills) = loadState(emptyList<InvoiceRec>(), reload) {
        withContext(Dispatchers.IO) { loadInvoices(ctx, false) }
    }
    val (quotes, _) = loadState(emptyList<InvoiceRec>(), reload) {
        withContext(Dispatchers.IO) { loadQuotes(ctx) }
    }
    val (hits, loadingHits) = loadState(emptyList<BillHit>(), query, reload) {
        withContext(Dispatchers.IO) { if(query.trim().length >= 2) searchBills(ctx, query) else emptyList() }
    }
    fun openBill(ms: Long) {
        scope.launch {
            busy = true
            val f = withContext(Dispatchers.IO) { renderBill(ctx, ms) }
            busy = false
            if(f != null) openPdf(ctx, f) else Toast.makeText(ctx, "This bill has no item details stored (saved by an older version), so it cannot be rebuilt", Toast.LENGTH_LONG).show()
        }
    }
    var cancelTarget by remember { mutableStateOf<Long?>(null) }
    var cancelReason by rememberSaveable { mutableStateOf("") }
    fun cancel(ms: Long, reason: String) {
        scope.launch {
            busy = true
            val ok = withContext(Dispatchers.IO) { cancelBill(ctx, ms, reason.ifBlank { "Cancelled" }) }
            busy = false
            reload++
            Toast.makeText(ctx, if(ok) "Bill cancelled and stock returned" else "Could not cancel this bill", Toast.LENGTH_LONG).show()
        }
    }
    fun convertQuote(ms: Long) {
        scope.launch {
            busy = true
            val f = withContext(Dispatchers.IO) { convertQuoteToInvoice(ctx, ms) }
            busy = false
            if(f != null) {
                Toast.makeText(ctx, "Quotation converted into an invoice", Toast.LENGTH_LONG).show()
                reload++
                openPdf(ctx, f)
            } else {
                Toast.makeText(ctx, "Could not convert this quotation", Toast.LENGTH_LONG).show()
            }
        }
    }
    fun shareBill(ms: Long) {
        scope.launch {
            busy = true
            val f = withContext(Dispatchers.IO) { renderBill(ctx, ms) }
            busy = false
            if(f != null) sharePdf(ctx, f) else Toast.makeText(ctx, "This bill has no item details stored (saved by an older version), so it cannot be rebuilt", Toast.LENGTH_LONG).show()
        }
    }
    if(cancelTarget != null) AlertDialog(
        onDismissRequest = { cancelTarget = null },
        title = { Text("Cancel this bill?") },
        text = { Column {
            Text("The bill stops counting in reports, search and the ledger, and its goods go back into stock. The record is kept for the audit trail.", fontSize = 13.sp)
            OutlinedTextField(cancelReason, {cancelReason=it}, label={Text("Reason (optional)")}, modifier=Modifier.fillMaxWidth(),
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
        } },
        confirmButton = { TextButton(onClick = { val t = cancelTarget; cancelTarget = null; if(t != null) cancel(t, cancelReason); cancelReason = "" }) { Text("CANCEL BILL") } },
        dismissButton = { TextButton(onClick = { cancelTarget = null; cancelReason = "" }) { Text("KEEP") } }
    )
    Column(Modifier.padding(16.dp)) {
        Text("FILES", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(query, {query=it}, label={Text("Search IMEI, phone, buyer or invoice no")},
            leadingIcon = { Icon(Icons.Default.Search, "Search") }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
        if(busy) LoadingRow("Building the PDF...")
        else if(loadingBills || loadingHits) LoadingRow("Reading bills...")
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            TextButton(onClick = { showQuotes = false }) { Text(if(showQuotes) "BILLS (${bills.size})" else "BILLS (${bills.size})", fontWeight = if(!showQuotes) FontWeight.Bold else FontWeight.Normal) }
            TextButton(onClick = { showQuotes = true }) { Text("QUOTES (${quotes.size})", fontWeight = if(showQuotes) FontWeight.Bold else FontWeight.Normal) }
        }
        if(query.trim().length >= 2) {
            Text(if(hits.isEmpty()) "No bill matches" else "${hits.size} bill(s) match", fontSize = 12.sp)
            LazyColumn {
                items(hits) { hit ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(hit.rec.invNo, fontWeight = FontWeight.Bold)
                            Text("\u20b9${fmt(hit.rec.total)}", fontWeight = FontWeight.Bold)
                        }
                        Text(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(hit.rec.whenMs)) +
                             (if(hit.rec.buyer.isBlank()) "" else "  \u00b7  " + hit.rec.buyer), fontSize = 12.sp)
                        if(hit.serial.isNotBlank()) Text("IMEI: ${hit.serial}", fontSize = 12.sp, color = Color(0xFF2E7D32))
                        Row {
                            TextButton(onClick = { openBill(hit.rec.whenMs) }) { Text("VIEW", fontSize = 12.sp) }
                            TextButton(onClick = { shareBill(hit.rec.whenMs) }) { Text("SHARE", fontSize = 12.sp) }
                        }
                    }
                    Divider()
                }
            }
        } else if(showQuotes) {
            Text(if(quotes.isEmpty()) "No quotations saved yet - use the Quote screen on Entry" else "${quotes.size} quotation(s)", fontSize = 12.sp)
            LazyColumn {
                items(quotes) { rec ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(rec.invNo, fontWeight = FontWeight.Bold)
                            Text("\u20b9${fmt(rec.total)}", fontWeight = FontWeight.Bold)
                        }
                        Text(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(rec.whenMs)) +
                             (if(rec.buyer.isBlank()) "" else "  \u00b7  " + rec.buyer), fontSize = 12.sp)
                        Row {
                            TextButton(onClick = { convertQuote(rec.whenMs) }) { Text("CONVERT TO INVOICE", fontSize = 12.sp, color = Color(0xFF2E7D32)) }
                            TextButton(onClick = { openBill(rec.whenMs) }) { Text("VIEW", fontSize = 12.sp) }
                        }
                    }
                    Divider()
                }
            }
        } else {
            Text("${bills.size} bill(s) - PDFs are built when you view or share", fontSize = 12.sp)
            LazyColumn {
                items(bills) { rec ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(rec.invNo, fontWeight = FontWeight.Bold)
                            Text("\u20b9${fmt(rec.total)}", fontWeight = FontWeight.Bold)
                        }
                        Text(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(rec.whenMs)) +
                             (if(rec.buyer.isBlank()) "" else "  \u00b7  " + rec.buyer), fontSize = 12.sp)
                        Row {
                            TextButton(onClick = { openBill(rec.whenMs) }) { Text("VIEW", fontSize = 12.sp) }
                            TextButton(onClick = { shareBill(rec.whenMs) }) { Text("SHARE", fontSize = 12.sp) }
                            TextButton(onClick = { cancelTarget = rec.whenMs }) { Text("CANCEL", fontSize = 12.sp, color = Color.Red) }
                        }
                    }
                    Divider()
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = {
            scope.launch {
                val n = withContext(Dispatchers.IO) { freeStoredPdfs(ctx) }
                reload++
                Toast.makeText(ctx, if(n == 0) "Nothing stored to clear" else "Removed $n stored PDF(s)", Toast.LENGTH_LONG).show()
            }
        }) { Text("Free space - remove stored PDFs", fontSize = 12.sp) }
    }
}

@Composable fun SettingsScreen(hasPinSet: Boolean, onDataChanged: () -> Unit, onPinSave: (String)->Unit, startTab: String = "business") {
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("penkhata_data",Context.MODE_PRIVATE)}
    var backupPw by rememberSaveable { mutableStateOf("") }
    var pendingEncrypted by remember { mutableStateOf<ByteArray?>(null) }
    var restorePw by rememberSaveable { mutableStateOf("") }
    var askPassword by remember { mutableStateOf(false) }
    // encrypted backups are raw AES-GCM bytes: declaring them as zip made the picker
    // append ".zip" and every file manager try (and fail) to extract them
    fun writeBackup(uri: android.net.Uri?, encrypted: Boolean) {
        pickerInFlight = false
        if(uri == null) return
        try {
            val payload = backupPayload(ctx)
            if(encrypted) {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(encryptBytes(payload, backupPw)) }
                Toast.makeText(ctx, "Encrypted backup saved - keep the password safe", Toast.LENGTH_LONG).show()
            } else {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(payload) }
                Toast.makeText(ctx, "Backup saved", Toast.LENGTH_LONG).show()
            }
            // this copy left the phone, which is the only kind that survives losing it
            try {
                ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE).edit()
                    .putLong("lastOffDeviceMs", System.currentTimeMillis()).apply()
            } catch(e: Exception) { }
        } catch(e: Exception) {
            Toast.makeText(ctx, "Backup failed: " + (e.message ?: "unknown error"), Toast.LENGTH_LONG).show()
        }
    }
    val scope = rememberCoroutineScope()
    var confirmMaster by remember { mutableStateOf(false) }
    var restoreAuto by remember { mutableStateOf<File?>(null) }
    var autoReload by remember { mutableStateOf(0) }
     var mergeReload by remember { mutableStateOf(0) }
     var healthReload by remember { mutableStateOf(0) }
    var confirmAll by remember { mutableStateOf(false) }
    fun doRestoreBytes(bytes: ByteArray) {
        scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) { autoBackup(ctx) }
                val isZip = bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
                val msg = withContext(Dispatchers.IO) {
                    if(isZip) restoreZip(ctx, java.io.ByteArrayInputStream(bytes)) else restoreJson(ctx, String(bytes, Charsets.UTF_8))
                }
                onDataChanged()
                Toast.makeText(ctx, msg + (if(snap != null) " Previous data saved first." else ""), Toast.LENGTH_LONG).show()
            } catch(t: Throwable) {
                onDataChanged()
                Toast.makeText(ctx, "Restore stopped: " + (t.message ?: t.javaClass.simpleName) + ". Settings shows the details.", Toast.LENGTH_LONG).show()
                try { crashLogFile(ctx).writeText("Restore failed\n" + android.util.Log.getStackTraceString(t)) } catch(e: Exception) { }
            }
        }
    }
    fun doRestore(uri: android.net.Uri?) {
        pickerInFlight = false
        if(uri == null) return
        try {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
            if(isEncryptedBackup(bytes)) {
                pendingEncrypted = bytes; restorePw = ""; askPassword = true
            } else {
                scope.launch {
                    // nothing in a restore may take the app down: a half-done restore
                    // is recoverable, a crash is not
                    try {
                        val snap = withContext(Dispatchers.IO) { autoBackup(ctx) }
                        val isZip = bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
                        val msg = withContext(Dispatchers.IO) {
                            if(isZip) restoreZip(ctx, java.io.ByteArrayInputStream(bytes)) else restoreJson(ctx, String(bytes, Charsets.UTF_8))
                        }
                        onDataChanged()
                        Toast.makeText(ctx, msg + (if(snap != null) " Previous data saved first." else ""), Toast.LENGTH_LONG).show()
                    } catch(t: Throwable) {
                        onDataChanged()
                        Toast.makeText(ctx, "Restore stopped: " + (t.message ?: t.javaClass.simpleName) + ". Settings shows the details.", Toast.LENGTH_LONG).show()
                        try { crashLogFile(ctx).writeText("Restore failed\n" + android.util.Log.getStackTraceString(t)) } catch(e: Exception) { }
                    }
                }
            }
        } catch(e: Exception) {
            Toast.makeText(ctx, "Restore failed: " + (e.message ?: "unknown error"), Toast.LENGTH_LONG).show()
        }
    }
    var sName by remember{mutableStateOf(prefs.getString("sName","")?:"")}; var sState by remember{mutableStateOf(prefs.getString("sState","21")?:"21")}; var sPrefix by remember{mutableStateOf(prefs.getString("sPrefix","INV")?:"INV")}; var sAddr1 by remember{mutableStateOf(prefs.getString("sAddr1","")?:(prefs.getString("sAddr","")?:"").lineSequence().firstOrNull()?.trim()?:"")}; var sAddr2 by remember{mutableStateOf(prefs.getString("sAddr2","")?:(prefs.getString("sAddr","")?:"").lineSequence().drop(1).joinToString(" ").trim())}; var sPhone by remember{mutableStateOf(prefs.getString("sPhone","")?:"")}; var sEmail by remember{mutableStateOf(prefs.getString("sEmail","")?:"")}; var sLandmark by remember{mutableStateOf(prefs.getString("sLandmark","")?:"")}; var sPincode by remember{mutableStateOf(prefs.getString("sPincode","")?:"")}; var sUpi by remember{mutableStateOf(prefs.getString("sUpi","")?:"")}; var sGst by remember{mutableStateOf(prefs.getString("sGst","")?:"")}; var sBank by remember{mutableStateOf(prefs.getString("sBank","")?:"")}; var sIfsc by remember{mutableStateOf(prefs.getString("sIfsc","")?:"")}; var sJuris by remember{mutableStateOf(prefs.getString("sJuris","")?:"")}; var defTax by remember{mutableStateOf(prefs.getString("defTax","18")?:"18")}; var pendingPerson by remember { mutableStateOf<Person?>(null) }; var editPerson by remember { mutableStateOf<Person?>(null) }; var editName by remember { mutableStateOf("") }; var editRole by remember { mutableStateOf("") }; var editPhone by remember { mutableStateOf("") }; var editBranch by remember { mutableStateOf<Branch?>(null) }; var editCode by remember { mutableStateOf("") }; var editBName by remember { mutableStateOf("") }; var editSeries by remember { mutableStateOf("") }
    var editInvCode by remember { mutableStateOf("") }; var editGstin by remember { mutableStateOf("") }; var editNext by remember { mutableStateOf("1") }; var rolePin by remember { mutableStateOf("") }; var newPerson by remember{mutableStateOf("")}; var newRole by remember{mutableStateOf("MANAGER")}; var newPin by remember{mutableStateOf("")}; Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())){        Text("SETTINGS", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        var settingsTab by rememberSaveable { mutableStateOf(startTab) }
        var textSizeKey by remember { mutableStateOf(0) }
        var backupUnlocked by remember { mutableStateOf(false) }
        var backupPin by remember { mutableStateOf("") }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.SpaceBetween) {
            listOf("business" to "Business", "team" to "Team", "security" to "Security", "backup" to "Backup").forEach { (id, label) ->
                // a four-tab row with the default 24dp button padding clips the longer labels,
                // which is exactly what the launch screenshot caught
                Button(onClick = { settingsTab = id }, modifier = Modifier.weight(1f).padding(horizontal = 1.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if(settingsTab == id) Color(0xFF2E7D32) else Color.LightGray)) {
                    Text(label, fontSize = 11.sp, color = if(settingsTab == id) Color.White else Color.Black,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Visible, softWrap = false)
                }
            }
        }
if(settingsTab == "business") {
// the reader decides the size, not the screen
Card(Modifier.fillMaxWidth().padding(bottom = 6.dp)) { Column(Modifier.padding(10.dp)) {
    Text("Text size", fontWeight = FontWeight.Bold, fontSize = 12.sp)
    Text("Everything in the app grows. Choose what you can read without leaning in.",
        fontSize = 10.sp, color = Color.Gray)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        listOf("normal" to "Normal", "large" to "Large", "xlarge" to "Extra large").forEach { (id, label) ->
            val on = (prefs.getString("textSize", "normal") ?: "normal") == id
            Button(onClick = { TextSize.set(prefs, id); textSizeKey++ },
                modifier = Modifier.weight(1f).padding(horizontal = 2.dp).height(48.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if(on) Color(0xFF2E7D32) else Color(0xFFE0E6E0))) {
                Text(label, fontSize = 11.sp, color = if(on) Color.White else Color.Black, maxLines = 1)
            }
        }
    }
}}
OutlinedTextField(sName,{sName=it},label={Text("Firm Name")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sState,{sState=it},label={Text("My State Code (GST, e.g. 21)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next),modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sPrefix,{sPrefix=it},label={Text("Invoice Prefix")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sAddr1,{sAddr1=it},label={Text("Address Line 1")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sAddr2,{sAddr2=it},label={Text("Address Line 2")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sPhone,{sPhone=it},label={Text("Phone")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone, imeAction=ImeAction.Next),modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sEmail,{sEmail=it},label={Text("Email")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email, imeAction=ImeAction.Next),modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sLandmark,{sLandmark=it},label={Text("Landmark")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sPincode,{sPincode=it},label={Text("Pincode")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next),modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sUpi,{sUpi=it},label={Text("UPI ID (for the payment QR)")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sGst,{sGst=it},label={Text("GSTIN")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sBank,{sBank=it},label={Text("Bank Name & Acc")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sIfsc,{sIfsc=it},label={Text("IFSC")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(sJuris,{sJuris=it},label={Text("Jurisdiction")},modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); OutlinedTextField(defTax,{defTax=it},label={Text("Default Tax %")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Next),modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Text("PenKhata "+APP_VERSION, fontSize=12.sp, color=Color.Gray, modifier=Modifier.padding(top=8.dp)); val dbBills by produceState(initialValue = -1, ctx) { value = withContext(Dispatchers.IO) { countRows(ctx, "bills") } }; val dbStock by produceState(initialValue = -1, ctx) { value = withContext(Dispatchers.IO) { countRows(ctx, "stock") } }; Text("Database: " + (if(dbBills < 0) "reading..." else "$dbBills bills, $dbStock stock lines"), fontSize=12.sp, color=Color.Gray); Button(onClick={prefs.edit().putString("sName",sName).putString("sState",sState).putString("sPrefix",sPrefix).putString("sAddr1",sAddr1).putString("sAddr2",sAddr2).putString("sPhone",sPhone).putString("sEmail",sEmail).putString("sLandmark",sLandmark).putString("sPincode",sPincode).putString("sUpi",sUpi).putString("sGst",sGst).putString("sBank",sBank).putString("sIfsc",sIfsc).putString("sJuris",sJuris).putString("defTax",defTax).apply(); Toast.makeText(ctx,"Saved",Toast.LENGTH_SHORT).show()},modifier=Modifier.fillMaxWidth()){Text("SAVE")}; 
}
if(settingsTab == "team") {
Card(Modifier.padding(vertical=5.dp)){Column(Modifier.padding(10.dp)){
                val branches by produceState(initialValue = emptyList<Branch>(), ctx) { value = withContext(Dispatchers.IO) { loadBranches(ctx) } }
                val people by produceState(initialValue = emptyList<Person>(), ctx) { value = withContext(Dispatchers.IO) { loadPeople(ctx) } }
                Text("Outlet & Team", fontWeight=FontWeight.Bold)
                Divider(Modifier.padding(vertical=5.dp))
                Text("Acting as: " + activePerson(prefs) + " (" + activeRole(prefs) + ")", fontSize=13.sp, fontWeight=FontWeight.Bold)
                if(!isMultiOutlet(prefs)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Single outlet", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("Invoices are numbered " + (prefs.getString("sPrefix", "INV") ?: "INV") + "/" + fyLabel() + "/00001, with no branch code.", fontSize = 11.sp, color = Color.Gray)
                        }
                        TextButton(onClick = { prefs.edit().putBoolean("multiOutlet", true).apply(); onDataChanged() }) { Text("MORE THAN ONE", fontSize = 11.sp) }
                    }
                }
                if(isMultiOutlet(prefs)) branches.forEach { b ->
                    Row(Modifier.fillMaxWidth().clickable { prefs.edit().putString("activeBranch", b.code).apply(); onDataChanged() }.padding(vertical=3.dp), verticalAlignment=Alignment.CenterVertically){
                        Text(if(b.code == activeBranchCode(prefs)) "\u2714 " else "   ", fontSize=13.sp)
                        Text(b.code + " \u00b7 " + b.name, fontSize=13.sp, modifier=Modifier.weight(1f), maxLines=1)
                        Text(b.series + " \u00b7 next " + String.format("%05d", b.nextSerial), fontSize=11.sp, color=Color.Gray)
                        Text("  \u270e", fontSize=15.sp, modifier=Modifier.clickable {
                            editBranch = b; editCode = b.code; editBName = b.name; editSeries = b.series; editGstin = b.gstin; editNext = b.nextSerial.toString()
                            editInvCode = invoiceCodeOf(b, prefs)
                        })
                    }
                }
                Divider(Modifier.padding(vertical=4.dp))
                people.forEach { person ->
                    Row(Modifier.fillMaxWidth().clickable {
                        prefs.edit().putString("activePerson", person.name).putString("activeRole", person.role).apply(); onDataChanged()
                    }.padding(vertical=3.dp), verticalAlignment=Alignment.CenterVertically){
                        Text(if(person.name == activePerson(prefs)) "\u2714 " else "   ", fontSize=13.sp)
                        Text(person.name, fontSize=13.sp, modifier=Modifier.weight(1f), maxLines=1)
                        Text(person.role, fontSize=11.sp, color=if(person.role=="OWNER") Color(0xFF2E7D32) else Color.Gray)
                        Text("  \u270e", fontSize=15.sp, modifier=Modifier.clickable {
                            editPerson = person; editName = person.name; editRole = person.role; editPhone = person.phone
                        })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    OutlinedTextField(newPerson, {newPerson=it}, label={Text("Add person")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                    Spacer(Modifier.width(4.dp))
                    OutlinedTextField(newRole, {newRole=it}, label={Text("Role")}, modifier=Modifier.weight(0.7f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                }
                Button(onClick = {
                    if(newPerson.isNotBlank()) {
                        val role = newRole.trim().uppercase().let { if(it in listOf("OWNER","MANAGER","STOCK","REP")) it else "REP" }
                        scope.launch {
                            withContext(Dispatchers.IO) { savePerson(ctx, Person(0, newPerson.trim(), role, activeBranchCode(prefs), "", true)) }
                            newPerson=""; newRole="MANAGER"; onDataChanged()
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("ADD PERSON") }
                Text("OWNER: everything. MANAGER: billing, stock and this outlet's reports. STOCK: stock, purchases and audit. REP: billing and stock. Everyone can see stock in hand; only the OWNER can cancel a bill.", fontSize=11.sp, color=Color.Gray)
            }}
            
}
if(settingsTab == "security") {
val crashText by produceState(initialValue = "", ctx) { value = withContext(Dispatchers.IO) { readCrashLog(ctx) } }
            // Rule 56: the log of what was edited or deleted, and what it was before
            val auditRows by produceState(initialValue = emptyList<AuditEntry>(), ctx) {
                value = withContext(Dispatchers.IO) { loadAudit(ctx, 60) }
            }
            if(auditRows.isNotEmpty()) Card(Modifier.padding(vertical=5.dp)){Column(Modifier.padding(10.dp)){
                Text("What has been changed", fontWeight=FontWeight.Bold)
                Text("Rule 56 requires this. It cannot be edited or cleared from the app.", fontSize=10.sp, color=Color.Gray)
                Spacer(Modifier.height(4.dp))
                auditRows.take(40).forEach { a ->
                    val when_ = SimpleDateFormat("dd-MMM HH:mm", Locale.ENGLISH).format(Date(a.ms))
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(a.action + "  \u00b7  " + a.tbl + "  \u00b7  " + a.kkey, fontSize=11.sp, fontWeight=FontWeight.Bold, maxLines = 1)
                        Text(when_ + "  \u00b7  " + a.who, fontSize=9.sp, color=Color.Gray, maxLines = 1)
                        if(a.before.isNotBlank()) Text("was: " + a.before, fontSize=9.sp, color=Color(0xFFB26A00), maxLines = 2)
                        if(a.after.isNotBlank()) Text("now: " + a.after, fontSize=9.sp, color=Color(0xFF2E7D32), maxLines = 2)
                    }
                    Divider(color = Color(0x0F000000))
                }
            }}
            if(crashText.isNotBlank()) Card(Modifier.padding(vertical=5.dp)){Column(Modifier.padding(10.dp)){
                Text("Last error", fontWeight=FontWeight.Bold, color=Color.Red)
                Text(crashText.take(1200), fontSize=11.sp, color=Color.DarkGray)
                Row {
                    TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { clearCrashLog(ctx) }; onDataChanged() } }) { Text("CLEAR", fontSize=12.sp) }
                }
            }}
            Text("Lock after", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            Text("How long the app stays open before it asks for the PIN again.", fontSize = 11.sp, color = Color.Gray)
            val lockNow = prefInt(prefs, "lockMinutes", 5)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                listOf(-1 to "Never", 0 to "Now").forEach { pair ->
                    OutlinedButton(onClick = { prefs.edit().putInt("lockMinutes", pair.first).apply(); onDataChanged() },
                        modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(lockNow == pair.first) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(pair.second, fontSize = 11.sp, maxLines = 1, color = if(lockNow == pair.first) Color.White else Color.Black)
                    }
                }
                listOf(5, 10).forEach { v ->
                    OutlinedButton(onClick = { prefs.edit().putInt("lockMinutes", v).apply(); onDataChanged() },
                        modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(lockNow == v) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(v.toString() + "m", fontSize = 11.sp, maxLines = 1, color = if(lockNow == v) Color.White else Color.Black)
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                listOf(15, 20, 30).forEach { v ->
                    OutlinedButton(onClick = { prefs.edit().putInt("lockMinutes", v).apply(); onDataChanged() },
                        modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if(lockNow == v) Color(0xFF2E7D32) else Color.Transparent)) {
                        Text(v.toString() + " min", fontSize = 11.sp, maxLines = 1, color = if(lockNow == v) Color.White else Color.Black)
                    }
                }
            }
            Text(if(lockNow < 0) "The app will not lock itself. The PIN then protects only a cold start."
                 else if(lockNow == 0) "Locks as soon as you leave the app."
                 else "Locks after " + lockNow + " minutes away, or idle on the counter.",
                fontSize = 11.sp, color = if(lockNow < 0) Color(0xFFB26A00) else Color(0xFF2E7D32))
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(newPin,{newPin=it},label={Text(if(hasPinSet) "New PIN - blank then SAVE PIN removes the lock" else "Set Login PIN (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword, imeAction=ImeAction.Next),modifier=Modifier.fillMaxWidth(), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); 
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Button(onClick = {
                    onPinSave(newPin)
                    newPin = ""
                    Toast.makeText(ctx, if(hasPinSet) "PIN saved" else "PIN set - the app will lock now", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.weight(1f)) { Text("SAVE PIN") }
                Spacer(Modifier.width(6.dp))
                if(hasPinSet) OutlinedButton(onClick = {
                    onPinSave("")
                    newPin = ""
                    Toast.makeText(ctx, "Lock removed", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.weight(1f)) { Text("REMOVE LOCK") }
            }
}
if(settingsTab == "backup") {
            if(hasPin(prefs) && !backupUnlocked) {
                Card(Modifier.padding(vertical = 8.dp)) { Column(Modifier.padding(16.dp)) {
                    Text("Locked", fontWeight = FontWeight.Bold)
                    Text("Backup, restore and reset can destroy data, so they sit behind the owner PIN.", fontSize = 12.sp, color = Color.Gray)
                    OutlinedTextField(backupPin, {backupPin=it}, label={Text("Owner PIN")}, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword), modifier=Modifier.fillMaxWidth())
                    Button(onClick = {
                        if(pinMatches(prefs, backupPin)) { backupUnlocked = true; backupPin = "" }
                        else Toast.makeText(ctx, "Wrong PIN", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth()) { Text("UNLOCK") }
                }}
            } else {
Card(Modifier.padding(vertical=10.dp)){Column(Modifier.padding(10.dp)){ Text("Backup & Restore", fontWeight=FontWeight.Bold); Text("One file with your data, a readable XLSX copy and any stored PDFs. Add a password to encrypt it - there is no recovery if you forget it. The app PIN is never included.", fontSize=12.sp); OutlinedTextField(backupPw, {backupPw=it}, label={Text("Password (optional)")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) })); Spacer(Modifier.height(8.dp)); Button(onClick={
                val name = "penkhata-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ENGLISH).format(Date())
                pickerInFlight = true
                if(backupPw.isBlank())
                    launchPicker(ctx, createDocIntent("application/zip", "$name.zip"), MainActivity.RC_BACKUP) { uri -> writeBackup(uri, false) }
                else
                    launchPicker(ctx, createDocIntent("application/octet-stream", "$name.pkh"), MainActivity.RC_BACKUP_ENC) { uri -> writeBackup(uri, true) }
            }, modifier=Modifier.fillMaxWidth()){ Text("BACKUP DATA") }; Spacer(Modifier.height(6.dp)); Button(onClick={ pickerInFlight = true; launchPicker(ctx, openDocIntent("application/json","application/zip","text/plain","application/octet-stream"), MainActivity.RC_RESTORE) { uri -> doRestore(uri) } }, modifier=Modifier.fillMaxWidth()){ Text("RESTORE DATA") } }}; Card(Modifier.padding(vertical=10.dp)){Column(Modifier.padding(10.dp)){ Text("Reset", fontWeight=FontWeight.Bold); Text("Master reset clears bills, PDFs, customers, stock, ledger and expenses but keeps every setting on this screen. Total reset clears those as well and starts the app empty.", fontSize=12.sp); Spacer(Modifier.height(8.dp)); Button(onClick={ confirmMaster = true }, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFEF6C00))){ Text("MASTER RESET (KEEP SETTINGS)") }; Spacer(Modifier.height(6.dp)); Button(onClick={ confirmAll = true }, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFC62828))){ Text("TOTAL RESET (EVERYTHING)") } }};
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                pickerInFlight = true
                launchPicker(ctx, openDocIntent("application/json", "application/zip", "text/plain", "application/octet-stream"),
                    MainActivity.RC_MERGE) { uri ->
                    pickerInFlight = false
                    if(uri == null) return@launchPicker
                    scope.launch {
                        val report = withContext(Dispatchers.IO) {
                            try {
                                val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                                val text = backupTextFrom(raw)
                                mergeJson(ctx, text)
                            } catch(e: Exception) { MergeReport(error = e.message ?: "unknown") }
                        }
                        Toast.makeText(ctx, if(report.error.isNotBlank()) report.error
                            else "Merged: " + report.customers + " customers, " + report.stock + " units, " +
                                 report.bills + " bills" + (if(report.skipped > 0) ", " + report.skipped + " already here" else ""),
                            Toast.LENGTH_LONG).show()
                        mergeReload++
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("MERGE FROM ANOTHER PHONE") }
            Text("Adds what this phone does not have and changes nothing it does. Customers by phone number, units by IMEI, bills by invoice number.",
                fontSize = 10.sp, color = Color.Gray)
Card(Modifier.padding(vertical=6.dp)){Column(Modifier.padding(10.dp)){
    val autos = autoBackupFiles(ctx)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Auto backups (" + autos.size + ")", fontWeight = FontWeight.Bold)
        TextButton(onClick = { autoReload++ }) { Text("REFRESH", fontSize = 11.sp) }
    }
    Text("Saved automatically when you leave the app. The newest three are kept.",
        fontSize = 11.sp, color = Color.Gray)
    if(autos.isEmpty()) Text("None yet.", fontSize = 12.sp, color = Color.Gray)
    autos.forEach { f ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.name, fontSize = 12.sp, maxLines = 1)
                Text(fileSizeLabel(f.length()) + "  \u00b7  " +
                     SimpleDateFormat("dd-MMM  h:mm a", Locale.ENGLISH).format(Date(f.lastModified())),
                    fontSize = 11.sp, color = Color.Gray)
            }
            TextButton(onClick = { restoreAuto = f }) { Text("RESTORE", fontSize = 11.sp) }
        }
        Divider(color = Color(0x18000000))
    }
}}
}
// what is actually inside this phone: a zero row count is the difference between an empty screen
// and a restore that silently missed a table
Card(Modifier.padding(vertical=6.dp)){Column(Modifier.padding(10.dp)){
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("What is in this phone", fontWeight = FontWeight.Bold)
        TextButton(onClick = { healthReload++ }) { Text("REFRESH", fontSize = 11.sp) }
    }
    val health = remember(healthReload) { dataHealth(ctx) }
    val size = remember(healthReload) { dbSizeBytes(ctx) }
    val ok = remember(healthReload) { dbIntegrityOk(ctx) }
    Text(fileSizeLabel(size) + "   \u00b7   " + (if(ok) "integrity ok" else "INTEGRITY CHECK FAILED"),
        fontSize = 11.sp, fontWeight = FontWeight.Bold,
        color = if(ok) Color(0xFF2E7D32) else Color.Red)
    Spacer(Modifier.height(4.dp))
    health.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth()) {
            pair.forEach { (name, n) ->
                Text(name + "  " + n, fontSize = 11.sp, maxLines = 1,
                    color = if(n == 0) Color(0xFFB26A00) else Color(0xFF1A1A1A),
                    modifier = Modifier.weight(1f))
            }
            if(pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Text("A zero means that table is empty - the restore or the import did not bring it in.",
        fontSize = 10.sp, color = Color.Gray, modifier = Modifier.padding(top = 5.dp))
}}
     if(restoreAuto != null) AlertDialog(
        onDismissRequest = { restoreAuto = null },
        title = { Text("Restore this backup?") },
        text = { Column {
            Text(restoreAuto!!.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(fileSizeLabel(restoreAuto!!.length()) + "  \u00b7  " +
                 SimpleDateFormat("dd-MMM-yyyy h:mm a", Locale.ENGLISH).format(Date(restoreAuto!!.lastModified())), fontSize = 12.sp, color = Color.Gray)
            Spacer(Modifier.height(6.dp))
            Text("Everything in the app is replaced by what this file holds. Your current data is saved as an auto backup first.",
                fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            val f = restoreAuto; restoreAuto = null
            if(f != null) try { doRestoreBytes(f.readBytes()) } catch(e: Exception) {
                Toast.makeText(ctx, "Could not read that backup: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show()
            }
        }) { Text("RESTORE", color = Color.Red, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { restoreAuto = null }) { Text("CANCEL") } })
     if(editPerson != null) AlertDialog(
        onDismissRequest = { editPerson = null },
        title = { Text("Edit person") },
        text = { Column {
            OutlinedTextField(editName, {editName=it}, label={Text("Name")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            Row {
                OutlinedTextField(editRole, {editRole=it}, label={Text("Role")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(editPhone, {editPhone=it}, label={Text("Phone")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            }
            Text("Role must be OWNER, MANAGER or REP.", fontSize=11.sp, color=Color.Gray)
        } },
        confirmButton = { TextButton(onClick = {
            val p0 = editPerson
            if(p0 != null && editName.isNotBlank()) {
                val role = editRole.trim().uppercase().let { if(it in listOf("OWNER","MANAGER","STOCK","REP")) it else p0.role }
                val losingOwner = p0.role == "OWNER" && role != "OWNER" && ownerCount(ctx) <= 1
                if(losingOwner) {
                    Toast.makeText(ctx, "There must always be at least one OWNER", Toast.LENGTH_LONG).show()
                } else {
                    scope.launch {
                        withContext(Dispatchers.IO) { renamePerson(ctx, p0.id, editName.trim(), role, editPhone.trim()) }
                        if(activePerson(prefs) == p0.name) prefs.edit().putString("activePerson", editName.trim()).putString("activeRole", role).apply()
                        editPerson = null; onDataChanged()
                    }
                }
            }
        }) { Text("SAVE") } },
        dismissButton = { TextButton(onClick = {
            val p0 = editPerson
            if(p0 != null) {
                if(p0.role == "OWNER" && ownerCount(ctx) <= 1) {
                    Toast.makeText(ctx, "The last OWNER cannot be deleted", Toast.LENGTH_LONG).show()
                } else {
                    scope.launch {
                        withContext(Dispatchers.IO) { deletePerson(ctx, p0.id) }
                        if(activePerson(prefs) == p0.name) prefs.edit().putString("activePerson", "Owner").putString("activeRole", "OWNER").apply()
                        editPerson = null; onDataChanged()
                    }
                }
            }
        }) { Text("DELETE", color = Color.Red) } }
    )
    if(editBranch != null) AlertDialog(
        onDismissRequest = { editBranch = null },
        title = { Text("Edit outlet") },
        text = { Column {
            Row {
                OutlinedTextField(editCode, {editCode=it}, label={Text("Outlet code")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(editSeries, {editSeries=it}, label={Text("Series")}, modifier=Modifier.weight(1f), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                OutlinedTextField(editInvCode, { v -> editInvCode = v.uppercase().filter { it in 'A'..'Z' }.take(2) },
                    label={Text("Invoice code")}, modifier=Modifier.weight(0.45f), singleLine = true,
                    supportingText = { Text("2 letters", fontSize = 9.sp) })
                Spacer(Modifier.width(6.dp))
                Text("This, not the outlet code, begins every bill number: " + (editInvCode.ifBlank { "MM" }) + "/2627/0412/001. It cannot change once bills are issued.",
                    fontSize = 10.sp, color = Color.Gray, modifier = Modifier.weight(0.55f))
            }
            OutlinedTextField(editBName, {editBName=it}, label={Text("Outlet name")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(editGstin, {editGstin=it}, label={Text("GSTIN")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(editNext, {editNext=it}, label={Text("Next invoice number")}, modifier=Modifier.fillMaxWidth(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number, imeAction=ImeAction.Done))
            // the preview must show the number that will actually be printed, in the new shape
            val pvCode = editInvCode.uppercase().filter { it in 'A'..'Z' }.take(2).ifBlank { "IN" }
            val pvCal = Calendar.getInstance()
            val pvDdmm = String.format("%02d%02d", pvCal.get(Calendar.DAY_OF_MONTH), pvCal.get(Calendar.MONTH) + 1)
            val pvSerial = if(editBranch?.serialMonth == serialDayKey()) (editNext.toIntOrNull() ?: 1) else 1
            val pvNo = pvCode + "/" + fyLabel().replace("-", "") + "/" + pvDdmm + "/" + serialText(pvSerial)
            Text("Next bill: " + pvNo + "  (" + pvNo.length + " of 16 characters)",
                fontSize=11.sp, color= if(pvNo.length > 16) Color.Red else Color(0xFF2E7D32))
        } },
        confirmButton = { TextButton(onClick = {
            val b0 = editBranch
            if(b0 != null && editCode.isNotBlank()) {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        // a counter may be raised to meet the paper book, never lowered: a lowered
                        // counter hands a cancelled number to a new bill, and Table 13 stops adding up
                        val typed = editNext.toIntOrNull() ?: b0.nextSerial
                        val keep = if(b0.serialMonth == serialDayKey()) maxOf(typed, b0.nextSerial) else 1
                        saveBranch(ctx, b0.copy(invCode = editInvCode.uppercase().filter { it in 'A'..'Z' }.take(2),
                            code = editCode.trim(), name = editBName.trim(), series = editSeries.trim(),
                            gstin = editGstin.trim(), nextSerial = keep))
                    }
                    prefs.edit().putString("activeBranch", editCode.trim()).apply()
                    editBranch = null; onDataChanged()
                }
            }
        }) { Text("SAVE") } },
        dismissButton = { TextButton(onClick = { editBranch = null }) { Text("CLOSE") } }
    )
    if(pendingPerson != null) AlertDialog(
        onDismissRequest = { pendingPerson = null },
        title = { Text("Switch to " + (pendingPerson?.name ?: "") + "?") },
        text = { Column {
            Text("Enter the app PIN to act as " + (pendingPerson?.role ?: "") + ".", fontSize = 13.sp)
            OutlinedTextField(rolePin, {rolePin=it}, label={Text("PIN")}, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword, imeAction=ImeAction.Done),
                keyboardActions=KeyboardActions(onDone={ }),
                modifier=Modifier.fillMaxWidth())
        } },
        confirmButton = { TextButton(onClick = {
            val pp = pendingPerson
            if(pp != null && pinMatches(prefs, rolePin)) {
                prefs.edit().putString("activePerson", pp.name).putString("activeRole", pp.role).apply()
                pendingPerson = null; rolePin = ""; onDataChanged()
            } else {
                Toast.makeText(ctx, "Wrong PIN", Toast.LENGTH_SHORT).show()
            }
        }) { Text("SWITCH") } },
        dismissButton = { TextButton(onClick = { pendingPerson = null; rolePin = "" }) { Text("CANCEL") } }
    )
    if(askPassword) AlertDialog(
        onDismissRequest = { askPassword = false; pendingEncrypted = null },
        title = { Text("Backup password") },
        text = {
            Column {
                Text("This backup is encrypted. Enter the password you set when making it.", fontSize = 13.sp)
                OutlinedTextField(restorePw, {restorePw=it}, label={Text("Password")}, modifier=Modifier.fillMaxWidth(), keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next), keyboardActions=KeyboardActions(onNext={ focusManager.moveFocus(FocusDirection.Down) }))
            }
        },
        confirmButton = { TextButton(onClick = {
            val data = pendingEncrypted
            if(data != null) {
                scope.launch {
                    val plain = withContext(Dispatchers.IO) { decryptBytes(data, restorePw) }
                    if(plain == null) {
                        Toast.makeText(ctx, "Wrong password", Toast.LENGTH_LONG).show()
                    } else {
                        askPassword = false; pendingEncrypted = null
                        try {
                            val snap = withContext(Dispatchers.IO) { autoBackup(ctx) }
                            val msg = withContext(Dispatchers.IO) {
                                if(plain.size > 2 && plain[0] == 'P'.code.toByte() && plain[1] == 'K'.code.toByte()) restoreZip(ctx, ByteArrayInputStream(plain))
                                else restoreJson(ctx, String(plain, Charsets.UTF_8))
                            }
                            onDataChanged()
                            Toast.makeText(ctx, msg + (if(snap != null) " Previous data saved first." else ""), Toast.LENGTH_LONG).show()
                        } catch(t: Throwable) {
                            onDataChanged()
                            Toast.makeText(ctx, "Restore stopped: " + (t.message ?: t.javaClass.simpleName) + ". Settings shows the details.", Toast.LENGTH_LONG).show()
                            try { crashLogFile(ctx).writeText("Restore failed\n" + android.util.Log.getStackTraceString(t)) } catch(e: Exception) { }
                        }
                    }
                }
            }
        }) { Text("UNLOCK") } },
        dismissButton = { TextButton(onClick = { askPassword = false; pendingEncrypted = null }) { Text("CANCEL") } }
    )
    if(confirmMaster) AlertDialog(onDismissRequest={ confirmMaster = false }, title={ Text("Master reset?") }, text={ Text("Deletes every bill, PDF, customer, stock line, ledger entry and expense. Your outlet details and PIN stay.") }, confirmButton={ TextButton(onClick={ scope.launch { val n = withContext(Dispatchers.IO){ wipeTransactions(ctx) }; confirmMaster = false; onDataChanged(); Toast.makeText(ctx, "Cleared $n files.", Toast.LENGTH_LONG).show() } }){ Text("DELETE") } }, dismissButton={ TextButton(onClick={ confirmMaster = false }){ Text("CANCEL") } }); if(confirmAll) AlertDialog(onDismissRequest={ confirmAll = false }, title={ Text("Total reset?") }, text={ Text("Deletes everything: bills, PDFs, customers, stock, ledger, expenses, all settings and the PIN. The app goes back to a fresh install.") }, confirmButton={ TextButton(onClick={ scope.launch { val n = withContext(Dispatchers.IO){ wipeEverything(ctx) }; confirmAll = false; onDataChanged(); Toast.makeText(ctx, "Cleared $n files and all settings. Restart the app.", Toast.LENGTH_LONG).show() } }){ Text("DELETE EVERYTHING") } }, dismissButton={ TextButton(onClick={ confirmAll = false }){ Text("CANCEL") } }); Spacer(Modifier.height(60.dp))} }

// --- LOGIC ---
data class InvoiceRec(val invNo: String, val date: String, val whenMs: Long, val buyer: String, val buyerGst: String,
                      val total: Double, val taxable: Double, val cgst: Double, val sgst: Double, val igst: Double,
                      val tax: Double, val cogs: Double, val profit: Double, val interState: Boolean,
                      val paid: Double, val balance: Double,
                      val rates: Map<Double, Pair<Double, Double>>)
data class Expense(val id: Long, val ms: Long, val note: String, val amount: Double)

// Backups made before 3.6.2 lost the tax columns. Where a bill has lines but no tax,
// rebuild the aggregates from the lines so restored data is not shown as zero.
fun repairAggregates(ctx: Context): Int {
    var fixed = 0
    try {
        val w = db(ctx).writableDatabase
        // bills saved before the place of supply existed take it from the delivery state they
        // already carry, which is the same rule a new bill uses
        try {
            w.execSQL("UPDATE bills SET posState = bstate WHERE (posState IS NULL OR posState = '') AND IFNULL(bstate,'') <> ''")
        } catch(e: Exception) { noteLoadError("pos backfill", e) }
        // a restore lifts the freeze; put it back before anything else runs
        try {
            w.execSQL("""CREATE TRIGGER IF NOT EXISTS trg_bills_frozen_update
                BEFORE UPDATE ON bills WHEN OLD.reported = 1
                BEGIN SELECT RAISE(ABORT, 'This bill is in a filed return. Issue a credit note instead.'); END""")
            w.execSQL("""CREATE TRIGGER IF NOT EXISTS trg_bills_frozen_delete
                BEFORE DELETE ON bills WHEN OLD.reported = 1
                BEGIN SELECT RAISE(ABORT, 'This bill is in a filed return and cannot be deleted.'); END""")
        } catch(e: Exception) { noteLoadError("freeze restore", e) }
        val todo = mutableListOf<Pair<Long, Pair<Double, Double>>>()
        w.rawQuery("SELECT ms,lines,tax,total FROM bills", null).use { c ->
            while(c.moveToNext()) {
                val ms = c.getLong(0); val linesJson = c.getString(1) ?: "[]"
                if(c.getDouble(2) > 0.004 || c.getDouble(3) <= 0.004) continue
                var taxable = 0.0; var tax = 0.0
                try {
                    val arr = JSONArray(linesJson)
                    for(i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        taxable += o.optDouble("taxable", 0.0); tax += o.optDouble("tax", 0.0)
                    }
                } catch(e: Exception) { }
                if(tax > 0.004) todo.add(ms to (taxable to tax))
            }
        }
        for((ms, v) in todo) {
            val cv = android.content.ContentValues()
            cv.put("taxable", v.first); cv.put("tax", v.second)
            w.update("bills", cv, "ms=?", arrayOf(ms.toString()))
            w.rawQuery("SELECT bstate,seller FROM bills WHERE ms=?", arrayOf(ms.toString())).use { c ->
                if(c.moveToFirst()) {
                    val bstate = c.getString(0) ?: ""
                    val sstate = try { JSONObject(c.getString(1) ?: "{}").optString("state") } catch(e: Exception) { "" }
                    val inter = bstate.isNotBlank() && sstate.isNotBlank() && bstate.trim() != sstate.trim()
                    val cv2 = android.content.ContentValues()
                    if(inter) { cv2.put("igst", v.second); cv2.put("cgst", 0.0); cv2.put("sgst", 0.0); cv2.put("interState", 1) }
                    else { cv2.put("igst", 0.0); cv2.put("cgst", v.second/2); cv2.put("sgst", v.second/2); cv2.put("interState", 0) }
                    w.update("bills", cv2, "ms=?", arrayOf(ms.toString()))
                }
            }
            fixed++
        }
    } catch(e: Exception) { }
    return fixed
}
fun loadInvoices(ctx: Context, includeQuotes: Boolean = false): List<InvoiceRec> {
    val out = mutableListOf<InvoiceRec>()
    val where = if(includeQuotes) " WHERE cancelled=0" else " WHERE quote=0 AND cancelled=0"
    try {
        db(ctx).readableDatabase.rawQuery("SELECT inv,date,ms,buyer,bgst,total,taxable,cgst,sgst,igst,tax,cogs,profit,interState,paid,balance,lines FROM bills$where ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) {
                val rates = mutableMapOf<Double, Pair<Double, Double>>()
                try {
                    val arr = JSONArray(c.getString(16) ?: "[]")
                    for(i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val r = o.optDouble("taxRate", 0.0)
                        val prev = rates[r] ?: (0.0 to 0.0)
                        rates[r] = (prev.first + o.optDouble("taxable", 0.0)) to (prev.second + o.optDouble("tax", 0.0))
                    }
                } catch(e: Exception) { }
                out.add(InvoiceRec(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2), c.getString(3) ?: "", c.getString(4) ?: "",
                    c.getDouble(5), c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9), c.getDouble(10),
                    c.getDouble(11), c.getDouble(12), c.getInt(13) != 0, c.getDouble(14), c.getDouble(15), rates))
            }
        }
    } catch(e: Exception) { }
    return out
}
// Every buyer seen on a saved bill, newest first, for one-tap fill on the entry screen.
fun loadQuotes(ctx: Context): List<InvoiceRec> {
    val out = mutableListOf<InvoiceRec>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT inv,date,ms,buyer,bgst,total,taxable,cgst,sgst,igst,tax,cogs,profit,interState,paid,balance,lines FROM bills WHERE quote=1 AND cancelled=0 ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) {
                out.add(InvoiceRec(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2), c.getString(3) ?: "", c.getString(4) ?: "",
                    c.getDouble(5), c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9), c.getDouble(10),
                    c.getDouble(11), c.getDouble(12), c.getInt(13) != 0, c.getDouble(14), c.getDouble(15), emptyMap()))
            }
        }
    } catch(e: Exception) { }
    return out
}

// Turns a saved quotation into a real bill: new number, today's date, stock and
// invoice records updated exactly as if it had been typed in.
fun convertQuoteToInvoice(ctx: Context, quoteMs: Long): File? {
    val o = billJson(ctx, quoteMs) ?: return null
    val lines = mutableListOf<InvItem>()
    try {
        val arr = o.optJSONArray("lines") ?: JSONArray()
        for(i in 0 until arr.length()) {
            val l = arr.optJSONObject(i) ?: continue
            lines.add(InvItem(l.optString("desc"), l.optString("serial"), l.optString("hsn"),
                l.optDouble("qty", 1.0), l.optDouble("rate", 0.0), l.optString("unit"),
                l.optDouble("taxRate", 18.0), l.optDouble("discount", 0.0)))
        }
    } catch(e: Exception) { }
    if(lines.isEmpty()) return null
    val sel = o.optJSONObject("seller") ?: JSONObject()
    val seller = SellerInfo(sel.optString("name"), sel.optString("addr"), sel.optString("phone"), sel.optString("email"),
        sel.optString("landmark"), sel.optString("pincode"), sel.optString("gst"), sel.optString("bank"),
        sel.optString("ifsc"), sel.optString("juris"), sel.optString("upi"), sel.optString("state"))
    val buyer = BuyerInfo(o.optString("buyer"), o.optString("baddr1"), o.optString("baddr2"), o.optString("blmk"),
        o.optString("bpin"), o.optString("bphone"), o.optString("bgst"), o.optString("bstate"))
    val bd = o.optDouble("bd", 0.0); val exch = o.optDouble("exch", 0.0)
    val cash = o.optDouble("cash", 0.0); val upi = o.optDouble("upi", 0.0); val card = o.optDouble("card", 0.0)
    val calc = computeBill(lines, bd, exch, cash, upi, card, seller.state, buyer.state, discountDivisor(ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)))
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val invNo = nextInvoiceNo(ctx, prefs)
    val dateStr = SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date())
    val ms = System.currentTimeMillis()
    saveInvoiceData(ctx, ms, false, invNo, dateStr, o.optString("payMode"), o.optString("delNote"), buyer, seller,
        bd, exch, cash, upi, card, o.optString("finance"), calc, lines)
    deductStock(ctx, lines)
    bumpInvoiceNo(ctx, prefs)
    return createPdf(ctx, false, invNo, dateStr, o.optString("payMode"), o.optString("delNote"),
        seller.name, seller.addr, seller.phone, seller.email, seller.landmark, seller.pincode, seller.gst,
        seller.bank, seller.ifsc, seller.juris, buyer.name, buyer.addr1, buyer.addr2, buyer.landmark,
        buyer.pincode, buyer.phone, buyer.gst, buyer.state, lines, calc, o.optString("finance"), ms,
        seller.upi, billOutDir(ctx))
}

// Cancelling a bill: the record stays (for the audit trail) but it stops counting
// in reports, search and the ledger, and its goods go back into stock.
fun restoreStockForBill(ctx: Context, lines: List<InvItem>) {
    if(lines.isEmpty()) return
    val list = loadStock(ctx).toMutableList()
    var changed = false
    for(i in lines) {
        val idx = list.indexOfFirst { it.model.isNotBlank() && i.desc.lowercase().contains(it.model.lowercase()) }
        if(idx >= 0) {
            val e = list[idx]
            val imeis = e.imeiList().toMutableList()
            if(i.serial.isNotBlank() && !imeis.contains(i.serial)) imeis.add(i.serial)
            list[idx] = e.copy(qty = e.qty + i.qty.toInt(), imei = imeis.joinToString("\n"))
            changed = true
        }
    }
    if(changed) saveStock(ctx, list)
}
fun cancelBill(ctx: Context, ms: Long, reason: String): Boolean {
    return try {
        // once a bill is in a filed return it is frozen: a credit note is the only way back
        try {
            db(ctx).readableDatabase.rawQuery("SELECT IFNULL(reported,0) FROM bills WHERE ms = ?", arrayOf(ms.toString())).use { c ->
                if(c.moveToNext() && c.getInt(0) != 0) {
                    android.widget.Toast.makeText(ctx,
                        "This bill is in a filed return. Issue a credit note instead - the bill and the note both stay.",
                        android.widget.Toast.LENGTH_LONG).show()
                    return false
                }
            }
        } catch(e: Exception) { noteLoadError("freeze check", e) }
        val o = billJson(ctx, ms) ?: return false
        val lines = mutableListOf<InvItem>()
        val arr = o.optJSONArray("lines") ?: JSONArray()
        for(i in 0 until arr.length()) {
            val l = arr.optJSONObject(i) ?: continue
            lines.add(InvItem(l.optString("desc"), l.optString("serial"), l.optString("hsn"),
                l.optDouble("qty", 1.0), l.optDouble("rate", 0.0), l.optString("unit"),
                l.optDouble("taxRate", 18.0), l.optDouble("discount", 0.0)))
        }
        audit(ctx, "CANCEL", "bills", o.optString("inv"), "cancelled=0", "cancelled=1 | " + reason)
        val cv = android.content.ContentValues()
        cv.put("cancelled", 1); cv.put("cancelReason", reason)
        val n = db(ctx).writableDatabase.update("bills", cv, "ms=?", arrayOf(ms.toString()))
        if(n > 0) { restoreStockForBill(ctx, lines); true } else false
    } catch(e: Exception) { false }
}
// ---------------------------------------------------------------- customers
// One phone number, one customer. The name registered first is kept forever:
// overwriting it would rewrite history, and a bill from 2026 must still read the
// same in 2046.
fun findCustomerByPhone(ctx: Context, phone: String): BuyerInfo? {
    val p = phone.trim()
    if(p.length < 6) return null
    return try {
        db(ctx).readableDatabase.rawQuery("SELECT name,addr1,addr2,lmk,pin,gst,state FROM customers WHERE phone=?", arrayOf(p)).use { c ->
            if(c.moveToFirst()) BuyerInfo(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", p, c.getString(5) ?: "", c.getString(6) ?: "") else null
        }
    } catch(e: Exception) { null }
}
// Record a sale against a phone number. Existing names are never replaced.
fun upsertCustomer(ctx: Context, b: BuyerInfo, ms: Long) {
    if(b.phone.trim().length < 6) return
    try {
        val w = db(ctx).writableDatabase
        val phoneKey = b.phone.trim()
        var before = ""
        try {
            w.rawQuery("SELECT IFNULL(name,''),IFNULL(addr1,''),IFNULL(addr2,''),IFNULL(lmk,''),IFNULL(pin,''),IFNULL(gst,''),IFNULL(state,'') " +
                "FROM customers WHERE phone = ?", arrayOf(phoneKey)).use { c ->
                if(c.moveToNext()) before = listOf(c.getString(0), c.getString(1), c.getString(2),
                    c.getString(3), c.getString(4), c.getString(5), c.getString(6)).joinToString(" | ") { it ?: "" }
            }
        } catch(e: Exception) { }
        val afterText = listOf(b.name, b.addr1, b.addr2, b.landmark, b.pincode, b.gst, b.state).joinToString(" | ") { it ?: "" }
        if(before.isNotBlank() && before != afterText) audit(ctx, "EDIT", "customers", phoneKey, before, afterText)
        val cv = android.content.ContentValues()
        cv.put("phone", b.phone.trim()); cv.put("name", b.name.trim())
        cv.put("addr1", b.addr1); cv.put("addr2", b.addr2); cv.put("lmk", b.landmark)
        cv.put("pin", b.pincode); cv.put("gst", b.gst); cv.put("state", b.state)
        cv.put("firstMs", ms); cv.put("lastMs", ms); cv.put("bills", 1)
        w.insertWithOnConflict("customers", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
        w.execSQL("UPDATE customers SET lastMs=?, bills=bills+1 WHERE phone=?", arrayOf(ms, b.phone.trim()))
    } catch(e: Exception) { }
}
// Every bill carries the buyer's name, phone and address, so the customer master can always be
// rebuilt from history. The first name registered wins: an existing row is never overwritten.
fun rebuildCustomersFromBills(ctx: Context): Int {
    return try {
        val w = db(ctx).writableDatabase
        var seen = 0
        w.beginTransaction()
        try {
            // One statement, not one per bill. On a five thousand bill restore the row-by-row
            // version took twenty seconds, and it was all in this loop.
            // ORDER BY ms keeps the earliest bill first, so the name that sticks is the first one.
            w.execSQL("""INSERT OR IGNORE INTO customers(phone,name,addr1,addr2,lmk,pin,gst,state,firstMs,lastMs,bills)
                SELECT TRIM(bphone), TRIM(buyer), IFNULL(baddr1,''), IFNULL(baddr2,''), IFNULL(blmk,''),
                       IFNULL(bpin,''), IFNULL(bgst,''), IFNULL(bstate,''), ms, ms, 1
                FROM bills WHERE LENGTH(TRIM(IFNULL(bphone,''))) >= 6 ORDER BY ms""")
            seen = countRows(ctx, "customers")
            // the counters come from the bills, so a rebuilt row is right even if the bill was
            // restored long after the customer row was first written
            w.execSQL("""UPDATE customers SET
                firstMs = (SELECT MIN(ms) FROM bills WHERE bills.bphone = customers.phone),
                lastMs  = (SELECT MAX(ms) FROM bills WHERE bills.bphone = customers.phone),
                bills   = (SELECT COUNT(*) FROM bills WHERE bills.bphone = customers.phone)
                WHERE EXISTS (SELECT 1 FROM bills WHERE bills.bphone = customers.phone)""")
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        seen
    } catch(e: Exception) { 0 }
}

// ---------------------------------------------------------------- price protection
// When a brand cuts the price, it owes the dealer for the stock the dealer was holding on the day
// of the cut. That is computable: units received before that day and not yet sold on it.
data class PriceDrop(val id: Long, val sku: String, val model: String, val oldDp: Double, val newDp: Double,
                     val effectiveMs: Long, val heldUnits: Double, val claimAmt: Double, val note: String)

fun loadSkuOptions(ctx: Context): List<String> {
    val out = mutableListOf<String>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT sku FROM skus ORDER BY sku", null).use { c ->
            while(c.moveToNext()) { val v = c.getString(0) ?: ""; if(v.isNotBlank()) out.add(v) }
        }
    } catch(e: Exception) { }
    return out
}

fun loadPriceDrops(ctx: Context): List<PriceDrop> {
    val out = mutableListOf<PriceDrop>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id, IFNULL(sku,''), IFNULL(model,''), IFNULL(oldDp,0), IFNULL(newDp,0), " +
            "IFNULL(effectiveMs,0), IFNULL(heldUnits,0), IFNULL(claimAmt,0), IFNULL(note,'') FROM price_drops ORDER BY effectiveMs DESC",
            null).use { c ->
            while(c.moveToNext()) out.add(PriceDrop(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                c.getDouble(3), c.getDouble(4), c.getLong(5), c.getDouble(6), c.getDouble(7), c.getString(8) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}

// Units of this SKU that were in the shop on that day: received before it, not sold on or before it.
fun unitsHeldOn(ctx: Context, sku: String, atMs: Long): Double {
    var n = 0.0
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM units u JOIN grn g ON g.id = u.grnId " +
            "WHERE u.sku = ? AND IFNULL(g.createdAt,0) <= ? AND (IFNULL(u.billMs,0) = 0 OR u.billMs >= ?)",
            arrayOf(sku, atMs.toString(), atMs.toString())).use { c -> if(c.moveToNext()) n = c.getDouble(0) }
    } catch(e: Exception) { }
    return n
}

fun savePriceDrop(ctx: Context, d: PriceDrop): Long {
    return try {
        val cv = android.content.ContentValues()
        cv.put("sku", d.sku); cv.put("model", d.model); cv.put("oldDp", d.oldDp); cv.put("newDp", d.newDp)
        cv.put("effectiveMs", d.effectiveMs); cv.put("heldUnits", d.heldUnits); cv.put("claimAmt", d.claimAmt)
        cv.put("note", d.note); cv.put("createdMs", System.currentTimeMillis())
        val dbh = db(ctx).writableDatabase
        if(d.id > 0) { dbh.update("price_drops", cv, "id = ?", arrayOf(d.id.toString())); d.id }
        else dbh.insert("price_drops", null, cv)
    } catch(e: Exception) { -1L }
}

// ---------------------------------------------------------------- automatic backup
// One system, not two: autoBackup() already writes a copy beside the app before anything
// destructive. This just decides when a quiet daily copy is due, so a shop that never presses
// BACKUP still has one from today.
fun autoBackupIfDue(ctx: Context): String? {
    return try {
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        val last = prefLong(prefs, "lastAutoBackupMs", 0L)
        val now = System.currentTimeMillis()
        // twenty hours, not twenty-four: a shop that opens early still gets its copy that morning
        if(now - last < 20L * 3600L * 1000L) return null
        val f = autoBackup(ctx) ?: return "Automatic backup failed: could not write the file"
        prefs.edit().putLong("lastAutoBackupMs", now).apply()
        "Automatic backup: " + f.name
    } catch(e: Exception) { "Automatic backup failed: " + (e.message ?: "unknown") }
}

fun autoBackupInfo(ctx: Context): Pair<Long, Int> {
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val last = prefLong(prefs, "lastAutoBackupMs", 0L)
    return last to autoBackupFiles(ctx).size
}

// ---------------------------------------------------------------- merge from another phone
// Restore replaces. Two counters need the opposite: bring in what this phone does not have and
// touch nothing it already does. Natural keys only - a phone number, an IMEI, an invoice number -
// because a row id on one phone means nothing on another.
data class MergeReport(val customers: Int = 0, val stock: Int = 0, val bills: Int = 0, val skipped: Int = 0,
                       val error: String = "")

// The merge takes the same file a restore does: a zip with backup.json in it, or the json itself.
fun backupTextFrom(bytes: ByteArray): String {
    val isZip = bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
    if(!isZip) return String(bytes, Charsets.UTF_8)
    ZipInputStream(BufferedInputStream(java.io.ByteArrayInputStream(bytes))).use { zis ->
        var entry = zis.nextEntry
        while(entry != null) {
            if(entry.name == "backup.json") return zis.readBytes().toString(Charsets.UTF_8)
            entry = zis.nextEntry
        }
    }
    return ""
}

fun mergeJson(ctx: Context, text: String): MergeReport {
    val root = try { JSONObject(text) } catch(e: Exception) { return MergeReport(error = "That file is not a PenKhata backup") }
    if(root.optString("type") != "penkhata-backup") return MergeReport(error = "That file is not a PenKhata backup")
    var customers = 0; var stock = 0; var bills = 0; var skipped = 0
    try {
        val w = db(ctx).writableDatabase
        w.beginTransaction()
        try {
            // a customer is the phone number; an existing name is never overwritten
            root.optJSONArray("customers")?.let { arr ->
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val phone = o.optString("phone").trim()
                    if(phone.isBlank()) { skipped++; continue }
                    val cv = android.content.ContentValues()
                    cv.put("phone", phone)
                    cv.put("name", o.optString("name")); cv.put("addr1", o.optString("addr1"))
                    cv.put("addr2", o.optString("addr2")); cv.put("lmk", o.optString("lmk"))
                    cv.put("pin", o.optString("pin")); cv.put("gst", o.optString("gst"))
                    cv.put("state", o.optString("state"))
                    cv.put("firstMs", o.optLong("firstMs", 0L)); cv.put("lastMs", o.optLong("lastMs", 0L))
                    cv.put("bills", o.optInt("bills", 0))
                    val id = w.insertWithOnConflict("customers", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
                    if(id == -1L) skipped++ else customers++
                }
            }
            // a unit is its IMEI
            root.optJSONArray("stock")?.let { arr ->
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val imei = o.optString("imei").trim()
                    if(imei.isBlank()) { skipped++; continue }
                    var exists = false
                    w.rawQuery("SELECT 1 FROM stock WHERE imei = ? LIMIT 1", arrayOf(imei)).use { c -> exists = c.moveToFirst() }
                    if(exists) { skipped++; continue }
                    val cv = android.content.ContentValues()
                    cv.put("model", o.optString("model")); cv.put("imei", imei)
                    cv.put("hsn", o.optString("hsn")); cv.put("cost", o.optDouble("cost", 0.0))
                    cv.put("mrp", o.optDouble("mrp", 0.0)); cv.put("qty", o.optInt("qty", 1))
                    cv.put("supplier", o.optString("supplier")); cv.put("addedOn", o.optString("addedOn"))
                    cv.put("brand", o.optString("brand")); cv.put("cls", o.optString("cls"))
                    try { w.insert("stock", null, cv); stock++ } catch(e: Exception) { skipped++ }
                }
            }
            // a bill is its invoice number on its date
            root.optJSONArray("invoices")?.let { arr ->
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val inv = o.optString("inv").trim(); val date = o.optString("date").trim()
                    if(inv.isBlank()) { skipped++; continue }
                    var exists = false
                    w.rawQuery("SELECT 1 FROM bills WHERE inv = ? AND date = ? LIMIT 1", arrayOf(inv, date)).use { c -> exists = c.moveToFirst() }
                    if(exists) { skipped++; continue }
                    // a fresh ms, so two phones cannot collide on the same millisecond
                    insertBillRow(w, o, System.currentTimeMillis() + bills); bills++
                }
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
    } catch(e: Exception) { return MergeReport(customers, stock, bills, skipped, "Merge failed: " + (e.message ?: "unknown")) }
    return MergeReport(customers, stock, bills, skipped)
}

// ---------------------------------------------------------------- off-device reminder
// A backup on the same phone protects against a bad restore, not against a lost phone. This asks,
// once a week, for one copy that leaves the device.
fun offDeviceDue(ctx: Context): Boolean {
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val last = prefLong(prefs, "lastOffDeviceMs", 0L)
    val snoozed = prefLong(prefs, "offDeviceSnoozedMs", 0L)
    val now = System.currentTimeMillis()
    val week = 7L * 24L * 3600L * 1000L
    if(now - snoozed < week) return false
    return last == 0L || now - last > week
}

fun offDeviceDaysAgo(ctx: Context): Int {
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val last = prefLong(prefs, "lastOffDeviceMs", 0L)
    if(last == 0L) return -1
    return ((System.currentTimeMillis() - last) / 86400000L).toInt()
}

fun snoozeOffDevice(ctx: Context) {
    try {
        ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE).edit()
            .putLong("offDeviceSnoozedMs", System.currentTimeMillis()).apply()
    } catch(e: Exception) { }
}

// ---------------------------------------------------------------- backup tables
// The tables a restore must carry. Everything a shop cannot re-enter by hand: what it received,
// what it owes, what it lent, what it is owed, and which schemes it is chasing.
val BACKUP_TABLES: List<Pair<String, List<String>>> = listOf(
    // the master data first: a restore that loses the catalogue is a shop that cannot bill
    "branches" to listOf("code","name","address","pincode","gstin","phone","state","series","nextSerial","invCode","serialMonth"),
    "people" to listOf("id","name","role","branch","phone","active"),
    "brands" to listOf("id","name"),
    "categories" to listOf("id","name"),
    "models" to listOf("id","brand","category","name"),
    "skus" to listOf("sku","brand","category","model","variant","hsn","gstRate","mrp","identType","modelId","modelCode",
        "dp","mop","cashPrice","cardPrice","financePrice"),
    "products" to listOf("id","brand","category","model","hsn","gstRate","mrp","warrantyMonths","serialised"),
    "distributors" to listOf("id","name","gstin","phone","address","creditLimit","creditDays","brands","active"),
    "dist_brands" to listOf("distributor","brand","categories"),
    "meta" to listOf("k","v"),
    "grn" to listOf("id","no","distributor","brand","date","docType","paperTotal","taxable","gst","total",
        "creditDays","status","branch","createdAt","reversal","reversedAt"),
    "grn_lines" to listOf("id","grnId","sku","model","variant","category","hsn","gstRate","units","price","taxable","identType"),
    "units" to listOf("id","grnId","lineId","sku","serial1","serial2","cost","dateIn","status","billMs"),
    "grn_payments" to listOf("id","grnId","distributor","ms","amount","mode","ref","note","kind"),
    "finance" to listOf("ms","inv","date","buyer","phone","lender","tenure","loanId","downCash","downCard",
        "downUpi","financed","dbd","dbdMode","disbursed","status","note","createdMs","settlementUtr","receivedAmt","settledDate"),
    "settlements" to listOf("utr","bank","date","amount","mode","note","createdMs"),
    "schemes" to listOf("id","name","brand","kind","scope","fromMs","toMs","perUnit","targetQty","targetAmt",
        "companyShare","claimByMs","claimedAmt","status","note","planNo","dealerShare","needsImei","noCombine","settleBy","settlement"),
    "scheme_models" to listOf("id","schemeId","modelCode","modelName","perUnit"),
    "scheme_claims" to listOf("id","schemeId","billMs","inv","day","modelCode","imei","qty","amount","status","note","createdMs"),
    "price_drops" to listOf("id","sku","model","oldDp","newDp","effectiveMs","heldUnits","claimAmt","note","createdMs"),
    "audits" to listOf("ms","date","branch","countedBy","note","bookUnits","countedUnits","varianceUnits","bookValue","varianceValue"),
    "audit_lines" to listOf("ms","stockId","model","brand","bookQty","countedQty","cost","missingSerials")
)

fun dumpTable(ctx: Context, table: String, cols: List<String>): org.json.JSONArray {
    val arr = org.json.JSONArray()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT " + cols.joinToString(",") + " FROM " + table, null).use { c ->
            while(c.moveToNext()) {
                val o = org.json.JSONObject()
                for((idx, col) in cols.withIndex()) {
                    when(c.getType(idx)) {
                        android.database.Cursor.FIELD_TYPE_INTEGER -> o.put(col, c.getLong(idx))
                        android.database.Cursor.FIELD_TYPE_FLOAT -> o.put(col, c.getDouble(idx))
                        android.database.Cursor.FIELD_TYPE_NULL -> o.put(col, org.json.JSONObject.NULL)
                        else -> o.put(col, c.getString(idx) ?: "")
                    }
                }
                arr.put(o)
            }
        }
    } catch(e: Exception) { }
    return arr
}

// Tables a restore could not write. Collected so the owner is told, instead of finding an empty
// screen later and wondering why.
val restoreProblems = mutableListOf<String>()

// The columns this build actually has. A backup written by a newer build can name columns that do
// not exist here; without this check every insert fails and the whole table vanishes in silence.
fun tableColumns(ctx: Context, table: String): Set<String> = try {
    db(ctx).readableDatabase.rawQuery("PRAGMA table_info(" + table + ")", null).use { c ->
        val out = mutableSetOf<String>()
        while(c.moveToNext()) out.add(c.getString(1) ?: "")
        out
    }
} catch(e: Exception) { emptySet() }

fun restoreTable(ctx: Context, table: String, cols: List<String>, arr: org.json.JSONArray): Int {
    var n = 0
    var firstError = ""
    try {
        val known = tableColumns(ctx, table)
        val use = if(known.isEmpty()) cols else cols.filter { it in known }
        if(use.isEmpty()) { restoreProblems.add(table + ": no matching columns"); return 0 }
        val w = db(ctx).writableDatabase
        w.delete(table, null, null)
        for(i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cv = android.content.ContentValues()
            for(col in use) {
                if(!o.has(col)) continue
                when(val v = o.opt(col)) {
                    null, org.json.JSONObject.NULL -> { }
                    is Number -> cv.put(col, v.toDouble())
                    is Boolean -> cv.put(col, if(v) 1 else 0)
                    else -> cv.put(col, v.toString())
                }
            }
            try {
                val row = w.insertWithOnConflict(table, null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                if(row >= 0) { n++; restoreTick() } else if(firstError.isEmpty()) firstError = "the database refused the row"
            } catch(e: Exception) { if(firstError.isEmpty()) firstError = e.message ?: e.javaClass.simpleName }
        }
    } catch(e: Exception) { if(firstError.isEmpty()) firstError = e.message ?: e.javaClass.simpleName }
    if(n < arr.length()) {
        restoreProblems.add(table + ": " + (arr.length() - n) + " of " + arr.length() + " rows not written" +
            (if(firstError.isEmpty()) "" else " - " + firstError))
    }
    return n
}

// ---------------------------------------------------------------- supplier payments
// A payment can settle one challan, or sit on the distributor's account as a lump sum and be
// applied later. Both are real, and confusing them is how a payable ledger stops reconciling.
data class GrnPayment(val id: Long, val grnId: Long, val distributor: String, val ms: Long, val amount: Double,
                      val mode: String, val ref: String, val note: String, val kind: String)

fun loadGrnPayments(ctx: Context, distributor: String = ""): List<GrnPayment> {
    val out = mutableListOf<GrnPayment>()
    try {
        val where = if(distributor.isBlank()) "" else " WHERE distributor = ?"
        val args = if(distributor.isBlank()) null else arrayOf(distributor)
        db(ctx).readableDatabase.rawQuery("SELECT id, IFNULL(grnId,0), IFNULL(distributor,''), IFNULL(ms,0), IFNULL(amount,0), " +
            "IFNULL(mode,'NEFT'), IFNULL(ref,''), IFNULL(note,''), IFNULL(kind,'CHALLAN') FROM grn_payments" + where + " ORDER BY ms DESC",
            args).use { c ->
            while(c.moveToNext()) out.add(GrnPayment(c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getLong(3),
                c.getDouble(4), c.getString(5) ?: "NEFT", c.getString(6) ?: "", c.getString(7) ?: "", c.getString(8) ?: "CHALLAN"))
        }
    } catch(e: Exception) { }
    return out
}

fun saveGrnPayment(ctx: Context, p: GrnPayment): Long {
    return try {
        val cv = android.content.ContentValues()
        cv.put("grnId", p.grnId); cv.put("distributor", p.distributor); cv.put("ms", p.ms); cv.put("amount", p.amount)
        cv.put("mode", p.mode); cv.put("ref", p.ref); cv.put("note", p.note); cv.put("kind", p.kind)
        val dbh = db(ctx).writableDatabase
        if(p.id > 0) { dbh.update("grn_payments", cv, "id = ?", arrayOf(p.id.toString())); p.id }
        else dbh.insert("grn_payments", null, cv)
    } catch(e: Exception) { -1L }
}

data class SupplierDue(val distributor: String, val billed: Double, val paid: Double, val unapplied: Double,
                       val creditLimit: Double, val creditDays: Int, val oldestMs: Long, val grns: Int) {
    val outstanding: Double get() = (billed - paid).coerceAtLeast(0.0)
    val overLimit: Boolean get() = creditLimit > 0.5 && outstanding > creditLimit
    val ageDays: Int get() = if(oldestMs <= 0) 0 else ((System.currentTimeMillis() - oldestMs) / 86400000L).toInt()
    val overdue: Boolean get() = creditDays > 0 && ageDays > creditDays
}

// What the shop owes each distributor, from the challans it has received and the money it has sent.
fun loadSupplierDues(ctx: Context): List<SupplierDue> {
    val out = mutableListOf<SupplierDue>()
    try {
        val billed = HashMap<String, Double>()
        val oldest = HashMap<String, Long>()
        val count = HashMap<String, Int>()
        db(ctx).readableDatabase.rawQuery("SELECT IFNULL(distributor,''), IFNULL(total,0), IFNULL(createdAt,0) FROM grn " +
            "WHERE IFNULL(total,0) > 0", null).use { c ->
            while(c.moveToNext()) {
                val d = (c.getString(0) ?: "").trim()
                if(d.isBlank()) continue
                billed[d] = (billed[d] ?: 0.0) + c.getDouble(1)
                val at = c.getLong(2)
                val prev = oldest[d] ?: 0L
                if(at > 0 && (prev == 0L || at < prev)) oldest[d] = at
                count[d] = (count[d] ?: 0) + 1
            }
        }
        val paidBy = HashMap<String, Double>()
        val unapplied = HashMap<String, Double>()
        db(ctx).readableDatabase.rawQuery("SELECT IFNULL(distributor,''), IFNULL(amount,0), IFNULL(kind,'CHALLAN') FROM grn_payments", null).use { c ->
            while(c.moveToNext()) {
                val d = (c.getString(0) ?: "").trim()
                val amt = c.getDouble(1)
                if((c.getString(2) ?: "CHALLAN") == "CHALLAN") paidBy[d] = (paidBy[d] ?: 0.0) + amt
                else unapplied[d] = (unapplied[d] ?: 0.0) + amt
            }
        }
        val limits = HashMap<String, Pair<Double, Int>>()
        db(ctx).readableDatabase.rawQuery("SELECT name, IFNULL(creditLimit,0), IFNULL(creditDays,0) FROM distributors", null).use { c ->
            while(c.moveToNext()) limits[(c.getString(0) ?: "").trim()] = c.getDouble(1) to c.getInt(2)
        }
        for((d, total) in billed) {
            val lim = limits[d] ?: (0.0 to 0)
            val paid = (paidBy[d] ?: 0.0) + (unapplied[d] ?: 0.0)
            out.add(SupplierDue(d, total, paid, unapplied[d] ?: 0.0, lim.first, lim.second, oldest[d] ?: 0L, count[d] ?: 0))
        }
    } catch(e: Exception) { }
    return out.sortedByDescending { it.outstanding }
}

// ---------------------------------------------------------------- daily summary
// Every report used to walk every bill. This table is written once when the bills change, and read
// in its place: 365 days x 8 brands stays a few thousand rows however many bills the shop has.
fun rebuildSalesDay(ctx: Context): Int {
    return try {
        val dbh = db(ctx).writableDatabase
        val agg = HashMap<String, DoubleArray>()   // "day|brand" -> units, value, cogs
        dbh.rawQuery("SELECT IFNULL(date,''), IFNULL(cogs,0), IFNULL(lines,'') FROM bills " +
            "WHERE IFNULL(quote,0) = 0 AND IFNULL(cancelled,0) = 0", null).use { c ->
            while(c.moveToNext()) {
                val day = (c.getString(0) ?: "").take(10)
                if(day.isBlank()) continue
                val cogs = c.getDouble(1)
                val arr = try { org.json.JSONArray(c.getString(2) ?: "[]") } catch(e: Exception) { org.json.JSONArray() }
                val units = HashMap<String, Double>()
                val amount = HashMap<String, Double>()
                var sum = 0.0
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val qty = o.optDouble("qty", 1.0)
                    val amt = qty * o.optDouble("rate", 0.0)
                    val b = o.optString("brand").ifBlank { "OTHER" }.uppercase(Locale.ENGLISH)
                    units[b] = (units[b] ?: 0.0) + qty
                    amount[b] = (amount[b] ?: 0.0) + amt
                    sum += amt
                }
                for(b in amount.keys) {
                    val row = agg.getOrPut(day + "|" + b) { DoubleArray(3) }
                    row[0] += units[b] ?: 0.0
                    row[1] += amount[b] ?: 0.0
                    row[2] += cogs * (if(sum > 0) (amount[b] ?: 0.0) / sum else 0.0)
                }
            }
        }
        dbh.beginTransaction()
        try {
            dbh.delete("sales_day", null, null)
            for((k, v) in agg) {
                val parts = k.split("|")
                if(parts.size < 2) continue
                val cv = android.content.ContentValues()
                cv.put("day", parts[0]); cv.put("brand", parts[1])
                cv.put("units", v[0]); cv.put("value", v[1]); cv.put("cogs", v[2])
                dbh.insertWithOnConflict("sales_day", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }
            dbh.setTransactionSuccessful()
        } finally { dbh.endTransaction() }
        agg.size
    } catch(e: Exception) { -1 }
}

data class DayBrand(val day: String, val brand: String, val units: Double, val value: Double)

fun loadSalesDay(ctx: Context, fromDay: String, toDay: String): List<DayBrand> {
    val out = mutableListOf<DayBrand>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT day, brand, IFNULL(units,0), IFNULL(value,0) FROM sales_day WHERE day >= ? AND day <= ? ORDER BY day DESC",
            arrayOf(fromDay, toDay)).use { c ->
            while(c.moveToNext()) out.add(DayBrand(c.getString(0) ?: "", c.getString(1) ?: "", c.getDouble(2), c.getDouble(3)))
        }
    } catch(e: Exception) { }
    return out
}

fun salesDayIsEmpty(ctx: Context): Boolean {
    return try {
        db(ctx).readableDatabase.rawQuery("SELECT COUNT(*) FROM sales_day", null).use { c -> c.moveToNext() && c.getInt(0) == 0 }
    } catch(e: Exception) { true }
}

// ---------------------------------------------------------------- margin
// The number a shop actually needs: what came in, minus what it cost, plus what the brand owes,
// minus what the shop itself gave away. A scheme that pays 3,500 but costs 700 is not 3,500 of income.
data class MarginBill(val ms: Long, val inv: String, val day: String, val sales: Double, val margin: Double)
data class MarginLine(val brand: String, val sales: Double, val cogs: Double, val scheme: Double,
                      val dealerShare: Double, val subsidy: Double,
                      val bills: List<MarginBill> = emptyList()) {
    val gross: Double get() = sales - cogs
    val net: Double get() = gross + scheme - dealerShare - subsidy
}

data class MarginReport(val lines: List<MarginLine> = emptyList(), val bills: Int = 0, val noCost: Int = 0,
                        val awaiting: Double = 0.0) {
    val sales: Double get() = lines.sumOf { it.sales }
    val cogs: Double get() = lines.sumOf { it.cogs }
    val scheme: Double get() = lines.sumOf { it.scheme }
    val dealerShare: Double get() = lines.sumOf { it.dealerShare }
    val subsidy: Double get() = lines.sumOf { it.subsidy }
    val gross: Double get() = sales - cogs
    val net: Double get() = gross + scheme - dealerShare - subsidy
}

fun loadMargin(ctx: Context, fromMs: Long, toMs: Long): MarginReport {
    val perBrand = LinkedHashMap<String, MutableList<Double>>()   // sales, cogs, scheme, share, subsidy
    val perBill = LinkedHashMap<String, MutableList<MarginBill>>()
    var bills = 0; var noCost = 0; var awaiting = 0.0
    try {
        val schemeByBill = HashMap<Long, Pair<Double, Double>>()
        // a scheme table missing a column must not blank the whole margin - it costs only the
        // scheme figures, which is what happened when s.dealerShare was absent
        // an install whose schemes table predates this column cannot heal itself if the open-time
        // migration never ran, so make sure of it here, where it is about to be read
        try {
            var hasShare = false
            db(ctx).readableDatabase.rawQuery("PRAGMA table_info(schemes)", null).use { c ->
                while(c.moveToNext()) if((c.getString(1) ?: "") == "dealerShare") hasShare = true
            }
            if(!hasShare) db(ctx).writableDatabase.execSQL("ALTER TABLE schemes ADD COLUMN dealerShare REAL DEFAULT 0")
        } catch(e: Exception) { noteLoadError("margin heal", e) }
        try {
            db(ctx).readableDatabase.rawQuery(
                "SELECT c.billMs, IFNULL(SUM(c.amount),0), IFNULL(SUM(c.qty * IFNULL(s.dealerShare,0)),0) " +
                "FROM scheme_claims c JOIN schemes s ON s.id = c.schemeId GROUP BY c.billMs", null).use { c ->
                while(c.moveToNext()) schemeByBill[c.getLong(0)] = c.getDouble(1) to c.getDouble(2)
            }
        } catch(e: Exception) { noteLoadError("margin scheme", e) }
        val subsidyByBill = HashMap<Long, Double>()
        try { db(ctx).readableDatabase.rawQuery(
            "SELECT ms, IFNULL(financed,0), IFNULL(receivedAmt,0), IFNULL(status,'PENDING') FROM finance", null).use { c ->
            while(c.moveToNext()) {
                val fin = c.getDouble(1); val rec = c.getDouble(2)
                if((c.getString(3) ?: "PENDING") == "SETTLED") {
                    if(fin - rec > 0.5) subsidyByBill[c.getLong(0)] = fin - rec
                } else awaiting += fin
            }
        } } catch(e: Exception) { noteLoadError("margin finance", e) }
        db(ctx).readableDatabase.rawQuery(
            "SELECT ms, IFNULL(total,0), IFNULL(cogs,0), IFNULL(lines,''), IFNULL(inv,''), IFNULL(date,'') FROM bills " +
            "WHERE ms >= ? AND ms < ? AND IFNULL(quote,0) = 0 AND IFNULL(cancelled,0) = 0",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) {
                bills++
                val ms = c.getLong(0); val total = c.getDouble(1); val cogs = c.getDouble(2)
                if(cogs <= 0.004) noCost++
                val arr = try { org.json.JSONArray(c.getString(3) ?: "[]") } catch(e: Exception) { org.json.JSONArray() }
                val lines = mutableListOf<Triple<String, Double, Double>>()   // brand, amount, share
                var sum = 0.0
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val amt = o.optDouble("qty", 1.0) * o.optDouble("rate", 0.0)
                    val brand = o.optString("brand").ifBlank { "OTHER" }.uppercase(Locale.ENGLISH)
                    lines.add(Triple(brand, amt, 0.0)); sum += amt
                }
                val sch = schemeByBill[ms] ?: (0.0 to 0.0)
                val sub = subsidyByBill[ms] ?: 0.0
                for((brand, amt, _) in lines) {
                    val share = if(sum > 0) amt / sum else 0.0
                    val row = perBrand.getOrPut(brand) { mutableListOf(0.0, 0.0, 0.0, 0.0, 0.0) }
                    row[0] += amt
                    row[1] += cogs * share
                    row[2] += sch.first * share
                    row[3] += sch.second * share
                    row[4] += sub * share
                    perBill.getOrPut(brand) { mutableListOf() }.add(MarginBill(
                        ms, c.getString(4) ?: "", c.getString(5) ?: "", amt,
                        amt - cogs * share + sch.first * share - sch.second * share - sub * share))
                }
                if(lines.isEmpty()) {
                    val row = perBrand.getOrPut("OTHER") { mutableListOf(0.0, 0.0, 0.0, 0.0, 0.0) }
                    row[0] += total; row[1] += cogs; row[2] += sch.first; row[3] += sch.second; row[4] += sub
                }
            }
        }
    } catch(e: Exception) { noteLoadError("margin", e); throw e }
    val out = perBrand.map { (b, v) ->
        MarginLine(b, v[0], v[1], v[2], v[3], v[4], perBill[b]?.sortedByDescending { it.ms } ?: emptyList())
    }.sortedByDescending { it.sales }
    return MarginReport(out, bills, noCost, awaiting)
}

// ---------------------------------------------------------------- schemes
// A scheme is money the brand owes the shop if the shop sells enough. The app's job is to keep the
// rules, count what qualifies, and show what is earned but not yet claimed.
data class SchemeSlab(val fromQty: Double, val toQty: Double, val perUnit: Double)
data class SchemeModel(val modelCode: String, val modelName: String, val perUnit: Double)
// A wrong bill from a filed month needs a credit note, not a cancellation. Cancelling removes it
// from the totals and leaves the return wrong; a credit note reverses it and both stay visible.
//
// The window runs to the thirtieth of November following that financial year.
fun creditNoteDeadline(billMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = billMs }
    val y = c.get(Calendar.YEAR); val m = c.get(Calendar.MONTH) + 1
    val fyStart = if(m >= 4) y else y - 1
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, fyStart + 1); set(Calendar.MONTH, Calendar.NOVEMBER); set(Calendar.DAY_OF_MONTH, 30)
        set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

// Its own series inside the same sixteen characters: the hyphen before the serial marks a credit
// note, so it can never collide with a bill number and still says which outlet issued it.
fun nextCreditNoteNo(ctx: Context, prefs: android.content.SharedPreferences): String {
    val branches = loadBranches(ctx)
    val b = branches.firstOrNull { it.code == activeBranchCode(prefs) } ?: branches.firstOrNull()
    val fy4 = fyLabel().replace("-", "")
    val c = Calendar.getInstance()
    val ddmm = String.format("%02d%02d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1)
    val code2 = if(b != null) invoiceCodeOf(b, prefs) else "IN"
    var n = 1
    try {
        db(ctx).readableDatabase.rawQuery("SELECT COUNT(*) FROM credit_notes WHERE cnNo LIKE ?",
            arrayOf(code2 + "/" + fy4 + "/" + ddmm + "-%")).use { cur -> if(cur.moveToNext()) n = cur.getInt(0) + 1 }
    } catch(e: Exception) { }
    return code2 + "/" + fy4 + "/" + ddmm + "-C" + String.format("%02d", n.coerceAtMost(99))
}

data class CreditNote(val id: Long, val cnNo: String, val billInv: String, val billMs: Long,
                      val date: String, val ms: Long, val taxable: Double, val cgst: Double,
                      val sgst: Double, val igst: Double, val tax: Double, val total: Double,
                      val reason: String, val who: String)

// Reverses the exact tax of the original. A credit note that rounds differently from the bill it
// corrects leaves a residue that never clears.
fun createCreditNote(ctx: Context, billMs: Long, reason: String): String {
    return try {
        val o = billJson(ctx, billMs) ?: return "That bill could not be read"
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        val inv = o.optString("inv")
        val taxable = o.optDouble("taxable", 0.0); val cgst = o.optDouble("cgst", 0.0)
        val sgst = o.optDouble("sgst", 0.0); val igst = o.optDouble("igst", 0.0)
        val tax = o.optDouble("tax", 0.0); val total = o.optDouble("total", 0.0)
        val cnNo = nextCreditNoteNo(ctx, prefs)
        val cv = android.content.ContentValues()
        cv.put("cnNo", cnNo); cv.put("billInv", inv); cv.put("billMs", billMs)
        cv.put("date", SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date()))
        cv.put("ms", System.currentTimeMillis())
        cv.put("taxable", taxable); cv.put("cgst", cgst); cv.put("sgst", sgst); cv.put("igst", igst)
        cv.put("tax", tax); cv.put("total", total); cv.put("reason", reason)
        cv.put("who", activePerson(prefs) + " (" + activeRole(prefs) + ")")
        db(ctx).writableDatabase.insert("credit_notes", null, cv)
        audit(ctx, "CREDIT NOTE", "bills", inv, "issued", cnNo + " | " + reason)
        cnNo
    } catch(e: Exception) { noteLoadError("credit note", e); "The credit note could not be saved" }
}

// Marking a month filed is what freezes it. Until this runs, a same-day mis-key is still a draft
// error and can simply be cancelled - which is the compromise the spec asks for.
fun markMonthFiled(ctx: Context, fromMs: Long, toMs: Long): Int {
    return try {
        val cv = android.content.ContentValues()
        cv.put("reported", 1)
        val n = db(ctx).writableDatabase.update("bills", cv, "ms >= ? AND ms < ? AND IFNULL(reported,0) = 0",
            arrayOf(fromMs.toString(), toMs.toString()))
        audit(ctx, "FREEZE", "bills", "month", "reported=0", "reported=1 | " + n + " bill(s)")
        n
    } catch(e: Exception) { noteLoadError("mark filed", e); 0 }
}

fun loadCreditNotes(ctx: Context, fromMs: Long, toMs: Long): List<CreditNote> {
    val out = mutableListOf<CreditNote>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT id,IFNULL(cnNo,''),IFNULL(billInv,''),IFNULL(billMs,0),IFNULL(date,''),IFNULL(ms,0)," +
            "IFNULL(taxable,0),IFNULL(cgst,0),IFNULL(sgst,0),IFNULL(igst,0),IFNULL(tax,0),IFNULL(total,0)," +
            "IFNULL(reason,''),IFNULL(who,'') FROM credit_notes WHERE ms >= ? AND ms < ? ORDER BY ms DESC",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) out.add(CreditNote(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                c.getLong(3), c.getString(4) ?: "", c.getLong(5), c.getDouble(6), c.getDouble(7), c.getDouble(8),
                c.getDouble(9), c.getDouble(10), c.getDouble(11), c.getString(12) ?: "", c.getString(13) ?: ""))
        }
    } catch(e: Exception) { noteLoadError("credit notes", e) }
    return out
}

// Rule 56: every entry edited or deleted where records are kept electronically must be logged.
// This writes; it never changes what the app does. The log cannot be edited from the app, which is
// the only way it means anything.
data class AuditEntry(val id: Long, val ms: Long, val who: String, val action: String,
                      val tbl: String, val kkey: String, val before: String, val after: String)

fun audit(ctx: Context, action: String, tbl: String, kkey: String, before: String, after: String) {
    try {
        val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
        val cv = android.content.ContentValues()
        cv.put("ms", System.currentTimeMillis())
        cv.put("who", activePerson(prefs) + " (" + activeRole(prefs) + ")")
        cv.put("action", action); cv.put("tbl", tbl); cv.put("kkey", kkey)
        cv.put("before", before.take(2000)); cv.put("after", after.take(2000))
        db(ctx).writableDatabase.insert("audit_log", null, cv)
    } catch(e: Exception) { noteLoadError("audit", e) }
}

fun loadAudit(ctx: Context, limit: Int = 200): List<AuditEntry> {
    val out = mutableListOf<AuditEntry>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT id,IFNULL(ms,0),IFNULL(who,''),IFNULL(action,''),IFNULL(tbl,''),IFNULL(kkey,'')," +
            "IFNULL(before,''),IFNULL(after,'') FROM audit_log ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())).use { c ->
            while(c.moveToNext()) out.add(AuditEntry(c.getLong(0), c.getLong(1), c.getString(2) ?: "",
                c.getString(3) ?: "", c.getString(4) ?: "", c.getString(5) ?: "",
                c.getString(6) ?: "", c.getString(7) ?: ""))
        }
    } catch(e: Exception) { noteLoadError("audit list", e) }
    return out
}

// A free replacement under warranty carries no GST and no credit reversal. Handing a customer a
// unit from shelf stock used to force a choice between inventing a sale and deleting the stock row;
// both are wrong. This is the document that is neither.
data class WarrantyClaim(val id: Long, val outSerial: String, val outModel: String,
                         val inSerial: String, val inModel: String, val brand: String,
                         val customerName: String, val customerPhone: String, val claimNo: String,
                         val ms: Long, val replenished: Boolean, val note: String)

fun saveWarrantyClaim(ctx: Context, wc: WarrantyClaim): Long = try {
    val w = db(ctx).writableDatabase
    val ms = if(wc.ms > 0) wc.ms else System.currentTimeMillis()
    val cv = android.content.ContentValues()
    cv.put("outSerial", wc.outSerial.trim()); cv.put("outModel", wc.outModel.trim())
    cv.put("inSerial", wc.inSerial.trim()); cv.put("inModel", wc.inModel.trim())
    cv.put("brand", wc.brand.trim()); cv.put("customerName", wc.customerName.trim())
    cv.put("customerPhone", wc.customerPhone.trim()); cv.put("claimNo", wc.claimNo.trim())
    cv.put("ms", ms); cv.put("replenished", if(wc.replenished) 1 else 0); cv.put("note", wc.note)
    val id = w.insertWithOnConflict("warranty_claims", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)

    // the replacement leaves stock, and no bill is made: zero tax, zero revenue
    if(wc.outSerial.isNotBlank()) {
        try {
            val cur = w.rawQuery("SELECT id, qty, imei FROM stock WHERE imei LIKE ?", arrayOf("%" + wc.outSerial.trim() + "%"))
            var rowId = -1L; var qty = 0; var imeis = ""
            cur.use { c -> if(c.moveToNext()) { rowId = c.getLong(0); qty = c.getInt(1); imeis = c.getString(2) ?: "" } }
            if(rowId >= 0) {
                val kept = imeis.split("\n").filter { it.trim().isNotEmpty() && it.trim() != wc.outSerial.trim() }
                val nq = (qty - 1).coerceAtLeast(0)
                if(nq <= 0) w.delete("stock", "id = ?", arrayOf(rowId.toString()))
                else {
                    val scv = android.content.ContentValues()
                    scv.put("qty", nq); scv.put("imei", kept.joinToString("\n"))
                    w.update("stock", scv, "id = ?", arrayOf(rowId.toString()))
                }
            }
        } catch(e: Exception) { noteLoadError("warranty stock", e) }
    }
    id
} catch(e: Exception) { noteLoadError("warranty", e); -1L }

fun loadWarrantyClaims(ctx: Context): List<WarrantyClaim> {
    val out = mutableListOf<WarrantyClaim>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT id,IFNULL(outSerial,''),IFNULL(outModel,''),IFNULL(inSerial,''),IFNULL(inModel,'')," +
            "IFNULL(brand,''),IFNULL(customerName,''),IFNULL(customerPhone,''),IFNULL(claimNo,''),IFNULL(ms,0)," +
            "IFNULL(replenished,0),IFNULL(note,'') FROM warranty_claims ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) out.add(WarrantyClaim(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                c.getString(3) ?: "", c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "",
                c.getString(7) ?: "", c.getString(8) ?: "", c.getLong(9), c.getInt(10) != 0, c.getString(11) ?: ""))
        }
    } catch(e: Exception) { noteLoadError("warranty list", e) }
    return out
}

// What the brand sends decides what the dealer must do. Three kinds, and only one of them
// changes the tax.
//   COMMERCIAL   a commercial credit note, no GST adjustment - do nothing, credit stays intact
//   GST_NOTE     a GST tax credit note - accept in IMS and reverse the matching input credit
//   PROMOTIONAL  payment for branding, exhibitions or campaigns - raise a tax invoice for it
val SETTLE_KINDS = listOf(
    "COMMERCIAL" to "Commercial note - no GST",
    "GST_NOTE" to "GST tax credit note - reverse credit",
    "PROMOTIONAL" to "Promotional service - raise an invoice")

fun settleLabel(k: String): String = SETTLE_KINDS.firstOrNull { it.first == k }?.second ?: k

// The input credit that has to be given back because a brand sent a GST tax credit note.
fun reversalDue(ctx: Context, fromMs: Long, toMs: Long): Double {
    return try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT IFNULL(SUM(c.amount),0) FROM scheme_claims c JOIN schemes s ON s.id = c.schemeId " +
            "WHERE s.settlement = 'GST_NOTE' AND c.billMs >= ? AND c.billMs < ? AND IFNULL(c.status,'') <> 'CANCELLED'",
            arrayOf(fromMs.toString(), toMs.toString())).use { c -> if(c.moveToNext()) c.getDouble(0) else 0.0 }
    } catch(e: Exception) { noteLoadError("reversal", e); 0.0 }
}

// Schemes that expect a tax invoice to be raised, because the brand paid for a service.
fun promotionalDue(ctx: Context, fromMs: Long, toMs: Long): Double {
    return try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT IFNULL(SUM(c.amount),0) FROM scheme_claims c JOIN schemes s ON s.id = c.schemeId " +
            "WHERE s.settlement = 'PROMOTIONAL' AND c.billMs >= ? AND c.billMs < ? AND IFNULL(c.status,'') <> 'CANCELLED'",
            arrayOf(fromMs.toString(), toMs.toString())).use { c -> if(c.moveToNext()) c.getDouble(0) else 0.0 }
    } catch(e: Exception) { noteLoadError("promotional", e); 0.0 }
}

data class Scheme(val id: Long, val name: String, val brand: String, val kind: String, val scope: String,
                  val fromMs: Long, val toMs: Long, val perUnit: Double, val targetQty: Double, val targetAmt: Double,
                  val companyShare: Double, val claimByMs: Long, val claimedAmt: Double, val status: String,
                  val note: String, val slabs: List<SchemeSlab> = emptyList(),
                  val planNo: String = "", val dealerShare: Double = 0.0, val needsImei: Boolean = false,
                  val noCombine: String = "", val settleBy: String = "Credit note",
                  // what the brand sends decides what the dealer must do. The Finance Act, 2026
                  // changed this: a payout is no longer always non-taxable.
                  val settlement: String = "COMMERCIAL",
                  val models: List<SchemeModel> = emptyList())

val SCHEME_KINDS = listOf("SLAB" to "Volume slabs", "FLAT" to "Per unit, flat", "TARGET" to "Target",
    "PROTECTION" to "Price protection")

fun loadSchemes(ctx: Context): List<Scheme> {
    val out = mutableListOf<Scheme>()
    try {
        val slabs = HashMap<Long, MutableList<SchemeSlab>>()
        db(ctx).readableDatabase.rawQuery("SELECT schemeId, fromQty, toQty, perUnit FROM scheme_slabs ORDER BY fromQty", null).use { c ->
            while(c.moveToNext()) slabs.getOrPut(c.getLong(0)) { mutableListOf() }
                .add(SchemeSlab(c.getDouble(1), c.getDouble(2), c.getDouble(3)))
        }
        val models = HashMap<Long, MutableList<SchemeModel>>()
        db(ctx).readableDatabase.rawQuery("SELECT schemeId, IFNULL(modelCode,''), IFNULL(modelName,''), IFNULL(perUnit,0) FROM scheme_models", null).use { c ->
            while(c.moveToNext()) models.getOrPut(c.getLong(0)) { mutableListOf() }
                .add(SchemeModel(c.getString(1) ?: "", c.getString(2) ?: "", c.getDouble(3)))
        }
        db(ctx).readableDatabase.rawQuery("SELECT id, IFNULL(name,''), IFNULL(brand,''), IFNULL(kind,'SLAB'), IFNULL(scope,''), " +
            "IFNULL(fromMs,0), IFNULL(toMs,0), IFNULL(perUnit,0), IFNULL(targetQty,0), IFNULL(targetAmt,0), " +
            "IFNULL(companyShare,0), IFNULL(claimByMs,0), IFNULL(claimedAmt,0), IFNULL(status,'OPEN'), IFNULL(note,''), " +
            "IFNULL(planNo,''), IFNULL(dealerShare,0), IFNULL(needsImei,0), IFNULL(noCombine,''), IFNULL(settleBy,'Credit note'), " +
            "IFNULL(settlement,'COMMERCIAL') " +
            "FROM schemes ORDER BY toMs DESC", null).use { c ->
            while(c.moveToNext()) {
                val id = c.getLong(0)
                out.add(Scheme(id, c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "SLAB",
                    c.getString(4) ?: "", c.getLong(5), c.getLong(6), c.getDouble(7), c.getDouble(8), c.getDouble(9),
                    c.getDouble(10), c.getLong(11), c.getDouble(12), c.getString(13) ?: "OPEN", c.getString(14) ?: "",
                    slabs[id] ?: emptyList(), c.getString(15) ?: "", c.getDouble(16), c.getInt(17) != 0,
                    c.getString(18) ?: "", c.getString(19) ?: "Credit note",
                    c.getString(20) ?: "COMMERCIAL", models[id] ?: emptyList()))
            }
        }
    } catch(e: Exception) { }
    return out
}

fun saveScheme(ctx: Context, s: Scheme): Long {
    return try {
        val cv = android.content.ContentValues()
        cv.put("name", s.name); cv.put("brand", s.brand); cv.put("kind", s.kind); cv.put("scope", s.scope)
        cv.put("fromMs", s.fromMs); cv.put("toMs", s.toMs); cv.put("perUnit", s.perUnit)
        cv.put("targetQty", s.targetQty); cv.put("targetAmt", s.targetAmt); cv.put("companyShare", s.companyShare)
        cv.put("claimByMs", s.claimByMs); cv.put("claimedAmt", s.claimedAmt); cv.put("status", s.status); cv.put("note", s.note)
        cv.put("planNo", s.planNo); cv.put("dealerShare", s.dealerShare); cv.put("needsImei", if(s.needsImei) 1 else 0)
        cv.put("noCombine", s.noCombine); cv.put("settleBy", s.settleBy)
        cv.put("settlement", s.settlement)
        val dbh = db(ctx).writableDatabase
        val id = if(s.id > 0) { dbh.update("schemes", cv, "id = ?", arrayOf(s.id.toString())); s.id }
                 else dbh.insert("schemes", null, cv)
        dbh.delete("scheme_slabs", "schemeId = ?", arrayOf(id.toString()))
        dbh.delete("scheme_models", "schemeId = ?", arrayOf(id.toString()))
        for(m in s.models) {
            val mv = android.content.ContentValues()
            mv.put("schemeId", id); mv.put("modelCode", m.modelCode); mv.put("modelName", m.modelName); mv.put("perUnit", m.perUnit)
            dbh.insert("scheme_models", null, mv)
        }
        for(sl in s.slabs) {
            val sv = android.content.ContentValues()
            sv.put("schemeId", id); sv.put("fromQty", sl.fromQty); sv.put("toQty", sl.toQty); sv.put("perUnit", sl.perUnit)
            dbh.insert("scheme_slabs", null, sv)
        }
        id
    } catch(e: Exception) { -1L }
}

data class SchemeProgress(val units: Double, val earned: Double, val slabLabel: String, val nextLabel: String)

// Counts what qualifies: brand and model scope, inside the scheme's own dates.
data class SchemeClaim(val id: Long, val schemeId: Long, val billMs: Long, val inv: String, val day: String,
                       val modelCode: String, val imei: String, val qty: Double, val amount: Double,
                       val status: String, val note: String)

fun loadClaims(ctx: Context, schemeId: Long): List<SchemeClaim> {
    val out = mutableListOf<SchemeClaim>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id, schemeId, billMs, IFNULL(inv,''), IFNULL(day,''), IFNULL(modelCode,''), " +
            "IFNULL(imei,''), IFNULL(qty,0), IFNULL(amount,0), IFNULL(status,'ELIGIBLE'), IFNULL(note,'') FROM scheme_claims " +
            "WHERE schemeId = ? ORDER BY billMs DESC", arrayOf(schemeId.toString())).use { c ->
            while(c.moveToNext()) out.add(SchemeClaim(c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3) ?: "",
                c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getDouble(7), c.getDouble(8),
                c.getString(9) ?: "ELIGIBLE", c.getString(10) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}

// Builds the claim list from the bills themselves: one row per unit sold inside the scheme period,
// carrying the IMEI that has to be uploaded. Statuses already set by the shop are kept, so a rebuild
// never undoes work - it only adds what is new and drops what no longer qualifies.
fun rebuildSchemeClaims(ctx: Context, scheme: Scheme, rows: List<SaleRow>): Int {
    return try {
        val dbh = db(ctx).writableDatabase
        val existing = HashMap<String, String>()
        dbh.rawQuery("SELECT billMs, imei, status FROM scheme_claims WHERE schemeId = ?",
            arrayOf(scheme.id.toString())).use { c ->
            while(c.moveToNext()) existing[c.getLong(0).toString() + "|" + (c.getString(1) ?: "")] = c.getString(2) ?: "ELIGIBLE"
        }
        val inPeriod = rows.filter { it.ms >= scheme.fromMs && it.ms <= scheme.toMs }
        val wanted = mutableListOf<Triple<SaleRow, String, Double>>()
        for(r in inPeriod) {
            if(scheme.models.isNotEmpty()) {
                val hit = scheme.models.firstOrNull { m -> m.modelCode.isNotBlank() &&
                    (r.model + " " + r.variant).contains(m.modelCode, true) }
                    ?: scheme.models.firstOrNull { m -> m.modelName.isNotBlank() &&
                        (r.model + " " + r.variant).contains(m.modelName, true) }
                if(hit != null) wanted.add(Triple(r, hit.modelCode, hit.perUnit))
            } else {
                val inScope = (scheme.brand.isBlank() || r.brand.equals(scheme.brand, true)) &&
                    (scheme.scope.isBlank() || (r.model + " " + r.variant).contains(scheme.scope, true))
                if(inScope) wanted.add(Triple(r, "", scheme.perUnit))
            }
        }
        dbh.beginTransaction()
        try {
            dbh.delete("scheme_claims", "schemeId = ?", arrayOf(scheme.id.toString()))
            for((r, code, perUnit) in wanted) {
                val cv = android.content.ContentValues()
                cv.put("schemeId", scheme.id); cv.put("billMs", r.ms); cv.put("inv", r.inv); cv.put("day", r.day)
                cv.put("modelCode", code); cv.put("imei", r.serial); cv.put("qty", r.qty)
                cv.put("amount", r.qty * perUnit)
                cv.put("status", existing[r.ms.toString() + "|" + r.serial] ?: "ELIGIBLE")
                cv.put("createdMs", System.currentTimeMillis())
                dbh.insert("scheme_claims", null, cv)
            }
            dbh.setTransactionSuccessful()
        } finally { dbh.endTransaction() }
        wanted.size
    } catch(e: Exception) { -1 }
}

fun setClaimStatus(ctx: Context, claimId: Long, status: String) {
    try { db(ctx).writableDatabase.execSQL("UPDATE scheme_claims SET status=? WHERE id=?", arrayOf(status, claimId.toString())) }
    catch(e: Exception) { }
}

fun schemeProgress(rows: List<SaleRow>, s: Scheme): SchemeProgress {
    val inPeriod = rows.filter { it.ms >= s.fromMs && it.ms <= s.toMs }
    // a scheme letter pays per model code: match the code inside the bill line, and pay that unit's rate
    if(s.models.isNotEmpty()) {
        var earned = 0.0; var units = 0.0
        for(r in inPeriod) {
            val hit = s.models.firstOrNull { m -> m.modelCode.isNotBlank() &&
                (r.model + " " + r.variant + " " + r.inv + " " + r.skuCode).contains(m.modelCode, true) }
                ?: s.models.firstOrNull { m -> m.modelName.isNotBlank() && (r.model + " " + r.variant).contains(m.modelName, true) }
            if(hit != null) { units += r.qty; earned += r.qty * hit.perUnit }
        }
        val codes = s.models.size
        return SchemeProgress(units, earned, codes.toString() + " model code(s)",
            if(units <= 0.0) "no sale has matched a model code yet" else "")
    }
    val inScope = inPeriod.filter { r ->
        (s.brand.isBlank() || r.brand.equals(s.brand, true)) &&
        (s.scope.isBlank() || (r.model + " " + r.variant).contains(s.scope, true))
    }
    val units = inScope.sumOf { it.qty }
    return when(s.kind) {
        "SLAB" -> {
            val hit = s.slabs.filter { units >= it.fromQty }.maxByOrNull { it.fromQty }
            val next = s.slabs.filter { units < it.fromQty }.minByOrNull { it.fromQty }
            SchemeProgress(units, if(hit == null) 0.0 else units * hit.perUnit,
                if(hit == null) "no slab yet" else hit.fromQty.toInt().toString() + "-" + hit.toQty.toInt().toString() + " @ \u20b9" + inr(hit.perUnit),
                if(next == null) "" else (next.fromQty - units).toInt().toString() + " more to reach \u20b9" + inr(next.perUnit) + "/unit")
        }
        "TARGET" -> {
            val done = units >= s.targetQty
            SchemeProgress(units, if(done) s.targetAmt else 0.0,
                if(done) "target met" else units.toInt().toString() + " of " + s.targetQty.toInt(),
                if(done) "" else (s.targetQty - units).toInt().toString() + " more to earn \u20b9" + inr(s.targetAmt))
        }
        else -> SchemeProgress(units, units * s.perUnit, "\u20b9" + inr(s.perUnit) + " per unit", "")
    }
}

// ---------------------------------------------------------------- price list
// A brand's price list is one row per model code, with a dealer price and a landing price for each
// way the customer can pay. Importing it is the difference between typing 300 models and picking a file.
data class PriceRow(val modelCode: String, val modelName: String, val dp: Double, val mop: Double,
                    val cash: Double, val card: Double, val finance: Double)

data class PricePlan(val rows: List<PriceRow> = emptyList(), val matched: Int = 0, val created: Int = 0,
                     val noCode: Int = 0, val skipped: Int = 0, val error: String = "")

fun parsePriceList(all: List<List<String>>): PricePlan {
    // find the header row: the one that mentions a model and a price
    var headerIdx = -1
    for((i, row) in all.withIndex()) {
        val t = row.joinToString(" ").uppercase(Locale.ENGLISH)
        if(t.contains("MODEL") && (t.contains("DP") || t.contains("MOP"))) { headerIdx = i; break }
    }
    if(headerIdx < 0) return PricePlan(error = "No header row found. A price list needs a MODEL column and a DP or MOP column.")
    val head = all[headerIdx].map { it.trim().uppercase(Locale.ENGLISH) }
    fun col(vararg names: String): Int = head.indexOfFirst { h -> names.any { n -> h == n || h.startsWith(n) } }
    val cCode = col("MODEL CODE", "MODELCODE", "MODEL CD")
    val cName = col("MODEL NAME", "MODEL")
    val cDp = col("DP")
    val cMop = col("MOP")
    val cCash = col("LANDING FOR CASH", "CASH LANDING", "CASH")
    val cCard = col("LANDING FOR CARD", "CARD LANDING", "CARD")
    val cFin = col("SF+ LANDING", "NBFC LANDING", "FINANCE")
    val rows = mutableListOf<PriceRow>()
    var noCode = 0
    for(i in (headerIdx + 1) until all.size) {
        val r = all[i]
        fun cell(idx: Int): String = if(idx >= 0 && idx < r.size) r[idx].trim() else ""
        fun num(idx: Int): Double = cell(idx).replace(",", "").replace("\u20b9", "").trim().toDoubleOrNull() ?: 0.0
        val code = cell(cCode).uppercase(Locale.ENGLISH)
        val name = cell(cName)
        val dp = num(cDp); val mop = num(cMop)
        if(code.isBlank() && name.isBlank()) continue
        if(dp <= 0.0 && mop <= 0.0) continue
        if(code.isBlank()) noCode++
        rows.add(PriceRow(code, name, dp, mop, num(cCash), num(cCard), num(cFin)))
    }
    if(rows.isEmpty()) return PricePlan(error = "The sheet has a header but no priced rows under it.")
    return PricePlan(rows, 0, 0, noCode)
}

// Stock received before a rate change and sold after it leaves a real input-credit mismatch: the
// credit taken on the purchase is more, or less, than the tax charged on the sale. This report
// names those units and the gap. It posts nothing.
data class StraddleRow(val model: String, val units: Int, val receivedRate: Double, val soldRate: Double,
                       val purchaseTax: Double, val saleTax: Double, val gap: Double)

fun loadStraddle(ctx: Context, fromMs: Long, toMs: Long): List<StraddleRow> {
    val buckets = LinkedHashMap<String, MutableList<Double>>()   // model|received|sold -> totals
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT IFNULL(l.model,''), IFNULL(l.hsn,''), IFNULL(l.gstRate,0), IFNULL(u.cost,0), IFNULL(u.billMs,0) " +
            "FROM units u JOIN grn_lines l ON l.id = u.lineId " +
            "WHERE u.status = 'SOLD' AND u.billMs >= ? AND u.billMs < ?",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) {
                val model = c.getString(0) ?: ""
                val hsn = c.getString(1) ?: ""
                val received = c.getDouble(2)
                val cost = c.getDouble(3)
                val billMs = c.getLong(4)
                // the rate charged on the sale is the one in force for that HSN on the bill's date
                val sold = rateOn(ctx, hsn, billMs, received)
                if(Math.abs(sold - received) < 0.01) continue
                // cost is a landing price, so the tax inside it is cost * r / (100 + r)
                val purchaseTax = if(received > 0) cost * received / (100.0 + received) else 0.0
                val saleTax = if(sold > 0) cost * sold / (100.0 + sold) else 0.0
                val key = model + "|" + received + "|" + sold
                val row = buckets.getOrPut(key) { mutableListOf(0.0, 0.0, 0.0) }
                row[0] += 1.0; row[1] += purchaseTax; row[2] += saleTax
            }
        }
    } catch(e: Exception) { noteLoadError("straddle", e) }
    return buckets.map { (k, v) ->
        val parts = k.split("|")
        StraddleRow(parts.getOrElse(0) { "" }, v[0].toInt(),
            parts.getOrElse(1) { "0" }.toDoubleOrNull() ?: 0.0,
            parts.getOrElse(2) { "0" }.toDoubleOrNull() ?: 0.0,
            v[1], v[2], v[1] - v[2])
    }.sortedByDescending { Math.abs(it.gap) }
}

// The GST rate in force for an HSN on a given day. Where no history exists for that code the
// product's own stored rate is used, because old products may carry no HSN at all.
fun rateOn(ctx: Context, hsn: String, ms: Long, fallback: Double): Double {
    val h = hsn.trim()
    if(h.isBlank()) return fallback
    return try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT rate FROM hsn_tax_rates WHERE hsn = ? AND validFrom <= ? AND (validTo = 0 OR validTo >= ?) " +
            "ORDER BY validFrom DESC LIMIT 1", arrayOf(h, ms.toString(), ms.toString())).use { c ->
            if(c.moveToNext()) c.getDouble(0) else fallback
        }
    } catch(e: Exception) { noteLoadError("rate history", e); fallback }
}

// One action instead of three hundred edits. Running it twice for the same date does not open a
// second row: the row in force closes and a new one opens, exactly as a price import does.
fun setHsnRate(ctx: Context, hsn: String, rate: Double, effectiveMs: Long, note: String = ""): Boolean {
    val h = hsn.trim()
    if(h.isBlank()) return false
    return try {
        val w = db(ctx).writableDatabase
        w.beginTransaction()
        try {
            val close = android.content.ContentValues()
            close.put("validTo", effectiveMs - 1)
            w.update("hsn_tax_rates", close, "hsn = ? AND validTo = 0", arrayOf(h))
            val cv = android.content.ContentValues()
            cv.put("hsn", h); cv.put("rate", rate.coerceIn(0.0, 100.0))
            cv.put("validFrom", effectiveMs); cv.put("validTo", 0L); cv.put("note", note)
            w.insert("hsn_tax_rates", null, cv)
            w.setTransactionSuccessful()
            true
        } finally { w.endTransaction() }
    } catch(e: Exception) { noteLoadError("rate change", e); false }
}

fun saveTradeIn(ctx: Context, t: TradeIn): Long = try {
    val w = db(ctx).writableDatabase
    val ms = if(t.ms > 0) t.ms else System.currentTimeMillis()
    val cv = android.content.ContentValues()
    cv.put("imei", t.imei.trim()); cv.put("model", t.model.trim()); cv.put("buyback", t.buyback)
    cv.put("sellerName", t.sellerName.trim()); cv.put("sellerPhone", t.sellerPhone.trim())
    cv.put("condition", t.condition); cv.put("declaration", if(t.declaration) 1 else 0)
    cv.put("ms", ms)
    w.insertWithOnConflict("trade_ins", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)

    // the phone enters stock as second-hand: no input credit was claimed on it, and it is marked
    // margin-eligible so the resale is taxed on the margin alone
    val scv = android.content.ContentValues()
    scv.put("model", t.model.trim())
    scv.put("imei", t.imei.trim())
    scv.put("hsn", "8517")
    scv.put("cost", t.buyback)
    scv.put("mrp", 0.0)
    scv.put("qty", 1)
    scv.put("supplier", "TRADE-IN")
    scv.put("addedOn", SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(ms)))
    scv.put("brand", "")
    scv.put("cls", "Second-hand")
    scv.put("variant", "")
    scv.put("marginScheme", 1)
    w.insertWithOnConflict("stock", null, scv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    ms
} catch(e: Exception) { noteLoadError("trade-in", e); -1L }

// The buyback for a serial, if that phone came in as a trade-in. Zero means ordinary stock.
fun tradeInBuyback(ctx: Context, imei: String): Double {
    val k = imei.trim()
    if(k.length < 6) return 0.0
    return try {
        db(ctx).readableDatabase.rawQuery("SELECT IFNULL(buyback,0) FROM trade_ins WHERE imei = ? LIMIT 1",
            arrayOf(k)).use { c -> if(c.moveToNext()) c.getDouble(0) else 0.0 }
    } catch(e: Exception) { 0.0 }
}

fun loadTradeIns(ctx: Context): List<TradeIn> {
    val out = mutableListOf<TradeIn>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT id,IFNULL(imei,''),IFNULL(model,''),IFNULL(buyback,0),IFNULL(sellerName,''),IFNULL(sellerPhone,'')," +
            "IFNULL(condition,''),IFNULL(declaration,0),IFNULL(ms,0),IFNULL(resaleMs,0),IFNULL(resalePrice,0) " +
            "FROM trade_ins ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) out.add(TradeIn(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                c.getDouble(3), c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "",
                c.getInt(7) != 0, c.getLong(8), c.getLong(9), c.getDouble(10)))
        }
    } catch(e: Exception) { noteLoadError("trade-ins", e) }
    return out
}

fun loadHsnRates(ctx: Context): List<Triple<String, Double, Long>> {
    val out = mutableListOf<Triple<String, Double, Long>>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT hsn, rate, validFrom FROM hsn_tax_rates WHERE validTo = 0 ORDER BY hsn", null).use { c ->
            while(c.moveToNext()) out.add(Triple(c.getString(0) ?: "", c.getDouble(1), c.getLong(2)))
        }
    } catch(e: Exception) { noteLoadError("hsn rates", e) }
    return out
}

// The price in force on a given day. A row with validTo 0 is still open.
data class PriceOn(val dp: Double, val mop: Double, val cash: Double, val card: Double,
                   val finance: Double, val fromMs: Long, val found: Boolean)

fun priceOn(ctx: Context, sku: String, ms: Long): PriceOn {
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT dp,mop,cashPrice,cardPrice,financePrice,validFrom FROM sku_price_history " +
            "WHERE sku = ? AND validFrom <= ? AND (validTo = 0 OR validTo >= ?) ORDER BY validFrom DESC LIMIT 1",
            arrayOf(sku, ms.toString(), ms.toString())).use { c ->
            if(c.moveToNext()) return PriceOn(c.getDouble(0), c.getDouble(1), c.getDouble(2),
                c.getDouble(3), c.getDouble(4), c.getLong(5), true)
        }
    } catch(e: Exception) { noteLoadError("price history", e) }
    return PriceOn(0.0, 0.0, 0.0, 0.0, 0.0, 0L, false)
}

// An import closes the row in force the day before, and opens a new one. Nothing is overwritten,
// so a question six months later - what did this cost in October - has an answer.
fun recordPrice(ctx: android.database.sqlite.SQLiteDatabase, sku: String, modelCode: String, brand: String,
                dp: Double, mop: Double, cash: Double, card: Double, finance: Double,
                effectiveMs: Long, source: String) {
    try {
        val close = android.content.ContentValues()
        close.put("validTo", effectiveMs - 1)
        ctx.update("sku_price_history", close, "sku = ? AND validTo = 0", arrayOf(sku))
        val cv = android.content.ContentValues()
        cv.put("sku", sku); cv.put("modelCode", modelCode); cv.put("brand", brand)
        cv.put("dp", dp); cv.put("mop", mop); cv.put("cashPrice", cash)
        cv.put("cardPrice", card); cv.put("financePrice", finance)
        cv.put("validFrom", effectiveMs); cv.put("validTo", 0L); cv.put("source", source)
        ctx.insert("sku_price_history", null, cv)
    } catch(e: Exception) { noteLoadError("price history write", e) }
}

fun applyPriceList(ctx: Context, plan: PricePlan, brand: String, createMissing: Boolean, effectiveMs: Long = System.currentTimeMillis()): PricePlan {
    var matched = 0; var created = 0; var skipped = 0
    try {
        val dbh = db(ctx).writableDatabase
        val byCode = HashMap<String, String>()   // modelCode -> sku
        dbh.rawQuery("SELECT sku, IFNULL(modelCode,'') FROM skus", null).use { c ->
            while(c.moveToNext()) {
                val code = (c.getString(1) ?: "").uppercase(Locale.ENGLISH)
                if(code.isNotBlank()) byCode[code] = c.getString(0) ?: ""
            }
        }
        dbh.beginTransaction()
        try {
            for(r in plan.rows) {
                val sku = byCode[r.modelCode]
                if(sku != null) {
                    val cv = android.content.ContentValues()
                    if(r.dp > 0) cv.put("dp", r.dp)
                    if(r.mop > 0) cv.put("mop", r.mop)
                    if(r.mop > 0) cv.put("mrp", r.mop)
                    if(r.cash > 0) cv.put("cashPrice", r.cash)
                    if(r.card > 0) cv.put("cardPrice", r.card)
                    if(r.finance > 0) cv.put("financePrice", r.finance)
                    if(cv.size() > 0) {
                        dbh.update("skus", cv, "sku = ?", arrayOf(sku))
                        recordPrice(dbh, sku, r.modelCode, brand, r.dp, r.mop, r.cash, r.card, r.finance,
                            effectiveMs, "import")
                        matched++
                    } else skipped++
                } else if(createMissing && r.modelCode.isNotBlank() && brand.isNotBlank()) {
                    val cv = android.content.ContentValues()
                    cv.put("sku", r.modelCode)
                    cv.put("brand", brand)
                    cv.put("category", "Mobile")
                    cv.put("model", r.modelName.ifBlank { r.modelCode })
                    cv.put("variant", "")
                    cv.put("hsn", "")
                    cv.put("gstRate", 18.0)
                    cv.put("mrp", r.mop)
                    cv.put("mop", r.mop)
                    cv.put("dp", r.dp)
                    cv.put("cashPrice", r.cash)
                    cv.put("cardPrice", r.card)
                    cv.put("financePrice", r.finance)
                    cv.put("modelCode", r.modelCode)
                    cv.put("identType", "SERIAL")
                    try {
                        dbh.insertWithOnConflict("skus", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                        recordPrice(dbh, r.modelCode, r.modelCode, brand, r.dp, r.mop, r.cash, r.card, r.finance,
                            effectiveMs, "import")
                        created++
                    }
                    catch(e: Exception) { skipped++ }
                } else skipped++
            }
            dbh.setTransactionSuccessful()
        } finally { dbh.endTransaction() }
    } catch(e: Exception) { return plan.copy(error = "Import failed: " + (e.message ?: "unknown")) }
    return plan.copy(matched = matched, created = created, skipped = skipped)
}

fun loadSkuPrices(ctx: Context): List<Pair<String, DoubleArray>> {
    val out = mutableListOf<Pair<String, DoubleArray>>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT sku, IFNULL(dp,0), IFNULL(mop,0), IFNULL(cashPrice,0), IFNULL(cardPrice,0), IFNULL(financePrice,0) FROM skus " +
            "WHERE IFNULL(mop,0) > 0 OR IFNULL(dp,0) > 0", null).use { c ->
            while(c.moveToNext()) out.add((c.getString(0) ?: "") to doubleArrayOf(c.getDouble(1), c.getDouble(2), c.getDouble(3), c.getDouble(4), c.getDouble(5)))
        }
    } catch(e: Exception) { }
    return out
}

// ---------------------------------------------------------------- GST returns
// GSTR-1 is not a report about the shop, it is a return about the tax. The shapes matter more than
// the totals: B2B invoice-wise, B2C split by size and by rate, and an HSN summary.
data class Gstr1Bill(val inv: String, val day: String, val buyer: String, val gstin: String, val state: String,
                     val taxable: Double, val cgst: Double, val sgst: Double, val igst: Double, val total: Double,
                     val interState: Boolean)

data class Gstr1(val b2b: List<Gstr1Bill> = emptyList(), val b2cLarge: List<Gstr1Bill> = emptyList(),
                 val b2cSmall: List<Gstr1Bill> = emptyList(), val cancelled: Int = 0,
                 val hsn: List<Triple<String, Double, Double>> = emptyList()) {
    val taxable: Double get() = b2b.sumOf { it.taxable } + b2cLarge.sumOf { it.taxable } + b2cSmall.sumOf { it.taxable }
    val cgst: Double get() = b2b.sumOf { it.cgst } + b2cLarge.sumOf { it.cgst } + b2cSmall.sumOf { it.cgst }
    val sgst: Double get() = b2b.sumOf { it.sgst } + b2cLarge.sumOf { it.sgst } + b2cSmall.sumOf { it.sgst }
    val igst: Double get() = b2b.sumOf { it.igst } + b2cLarge.sumOf { it.igst } + b2cSmall.sumOf { it.igst }
    val total: Double get() = taxable + cgst + sgst + igst
    val count: Int get() = b2b.size + b2cLarge.size + b2cSmall.size
}

// 2.5 lakh is the line the government draws between a B2C invoice that is listed and one that is
// only summarised - and it only applies to inter-state supply.
const val B2C_LARGE_LIMIT = 250000.0

fun loadGstr1(ctx: Context, fromMs: Long, toMs: Long): Gstr1 {
    val b2b = mutableListOf<Gstr1Bill>(); val large = mutableListOf<Gstr1Bill>(); val small = mutableListOf<Gstr1Bill>()
    val hsn = HashMap<String, DoubleArray>()
    var cancelled = 0
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT IFNULL(inv,''), IFNULL(date,''), IFNULL(buyer,''), IFNULL(bgst,''), IFNULL(bstate,''), " +
            "IFNULL(taxable,0), IFNULL(cgst,0), IFNULL(sgst,0), IFNULL(igst,0), IFNULL(total,0), IFNULL(interState,0), " +
            "IFNULL(cancelled,0), IFNULL(lines,'') FROM bills WHERE ms >= ? AND ms < ? AND IFNULL(quote,0) = 0 ORDER BY ms",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) {
                if(c.getInt(11) != 0) { cancelled++; continue }
                val b = Gstr1Bill(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "",
                    c.getString(3) ?: "", c.getString(4) ?: "", c.getDouble(5), c.getDouble(6), c.getDouble(7),
                    c.getDouble(8), c.getDouble(9), c.getInt(10) != 0)
                when {
                    b.gstin.isNotBlank() -> b2b.add(b)
                    b.interState && b.total > B2C_LARGE_LIMIT -> large.add(b)
                    else -> small.add(b)
                }
                // table 12: HSN-wise quantity, taxable value and tax
                val arr = try { org.json.JSONArray(c.getString(12) ?: "[]") } catch(e: Exception) { org.json.JSONArray() }
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val code = o.optString("hsn").ifBlank { "0000" }
                    val row = hsn.getOrPut(code) { DoubleArray(3) }
                    row[0] += o.optDouble("qty", 0.0)
                    row[1] += o.optDouble("taxable", 0.0)
                    row[2] += o.optDouble("tax", 0.0)
                }
            }
        }
    } catch(e: Exception) { }
    return Gstr1(b2b, large, small, cancelled,
        hsn.toList().sortedByDescending { it.second[1] }.map { Triple(it.first, it.second[1], it.second[2]) })
}

// ---------------------------------------------------------------- sales report
// One row per unit sold, taken from the bill lines, so the report can be sliced by brand,
// model, price band and day exactly like the register the shop already uses.
data class SaleRow(val ms: Long, val day: String, val inv: String, val brand: String, val model: String,
                   val variant: String, val cls: String, val qty: Double, val unitPrice: Double,
                   val serial: String = "", val skuCode: String = "") {
    val amount: Double get() = qty * unitPrice
}

// "OPPO A6X 5G (4/128)" -> OPPO A6X 5G | 4/128 ;  "GALAXY A36 8/128" -> GALAXY A36 | 8/128
fun splitModelVariant(desc: String): Pair<String, String> {
    val d = desc.trim()
    val bracket = Regex("""^(.*?)\s*\(([^)]+)\)\s*$""").find(d)
    if(bracket != null) return bracket.groupValues[1].trim() to bracket.groupValues[2].trim()
    val tail = Regex("""^(.*?)\s+(\d{1,3}\s*/\s*\d{1,4})$""").find(d)
    if(tail != null) return tail.groupValues[1].trim() to tail.groupValues[2].replace(" ", "")
    return d to ""
}

fun loadSalesRows(ctx: Context, fromMs: Long, toMs: Long): List<SaleRow> {
    val out = mutableListOf<SaleRow>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT ms, IFNULL(inv,''), IFNULL(date,''), IFNULL(lines,'') FROM bills " +
            "WHERE ms >= ? AND ms < ? AND IFNULL(quote,0) = 0 AND IFNULL(cancelled,0) = 0 ORDER BY ms",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) {
                val ms = c.getLong(0); val inv = c.getString(1) ?: ""; val date = c.getString(2) ?: ""
                val day = date.take(10)
                val arr = try { org.json.JSONArray(c.getString(3) ?: "[]") } catch(e: Exception) { org.json.JSONArray() }
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val desc = o.optString("desc")
                    val qty = o.optDouble("qty", 1.0)
                    val rate = o.optDouble("rate", 0.0)
                    val brand = o.optString("brand").ifBlank { "OTHER" }
                    val cls = o.optString("cls")
                    val (model, variant) = splitModelVariant(desc)
                    out.add(SaleRow(ms, day, inv, brand.uppercase(Locale.ENGLISH), model, variant, cls, qty, rate,
                        o.optString("serial"), o.optString("skuCode")))
                }
            }
        }
    } catch(e: Exception) { }
    return out
}

// the price bands the register uses
val PRICE_BANDS = listOf("<10K" to (0.0 to 10000.0), "10-15K" to (10000.0 to 15000.0),
    "15-20K" to (15000.0 to 20000.0), "20-30K" to (20000.0 to 30000.0), "30-40K" to (30000.0 to 40000.0),
    "40-70K" to (40000.0 to 70000.0), "70-100K" to (70000.0 to 100000.0), ">100K" to (100000.0 to Double.MAX_VALUE))

fun bandOf(price: Double): String = PRICE_BANDS.firstOrNull { price >= it.second.first && price < it.second.second }?.first ?: ">100K"

// ---------------------------------------------------------------- xlsx writing
// The smallest xlsx Excel will open: a zip of five XML parts, with inline strings so there is
// no shared-string table to get wrong.
fun xlsxBytes(rows: List<List<Any>>, sheetName: String = "Sheet1"): ByteArray {
    fun esc(v: String): String = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun colName(i: Int): String {
        var n = i + 1; var s = ""
        while(n > 0) { val r = (n - 1) % 26; s = ('A' + r) + s; n = (n - 1) / 26 }
        return s
    }
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
    sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
    for((r, row) in rows.withIndex()) {
        sb.append("<row r=\"").append(r + 1).append("\">")
        for((ci, cell) in row.withIndex()) {
            val ref = colName(ci) + (r + 1)
            when(cell) {
                is Number -> sb.append("<c r=\"").append(ref).append("\"><v>").append(cell).append("</v></c>")
                else -> sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                    .append(esc(cell.toString())).append("</t></is></c>")
            }
        }
        sb.append("</row>")
    }
    sb.append("</sheetData></worksheet>")
    val sheet = sb.toString()
    val contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
        "</Types>"
    val rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "</Relationships>"
    val workbook = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
        "<sheets><sheet name=\"" + esc(sheetName.take(28)) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"
    val wbRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "</Relationships>"
    val bos = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(bos).use { zip ->
        fun put(name: String, body: String) {
            zip.putNextEntry(java.util.zip.ZipEntry(name))
            zip.write(body.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml", contentTypes)
        put("_rels/.rels", rels)
        put("xl/workbook.xml", workbook)
        put("xl/_rels/workbook.xml.rels", wbRels)
        put("xl/worksheets/sheet1.xml", sheet)
    }
    return bos.toByteArray()
}

// ---------------------------------------------------------------- xlsx import
// A shop's sales register, read straight from the file their billing software gives them.
// No library: an xlsx is a zip of XML, and Android already reads both.
data class ImportLine(val desc: String, val brand: String, val cls: String, val serial: String, val qty: Double, val rate: Double)
data class ImportBill(val invNo: String, val date: String, val ms: Long, val name: String, val phone: String,
                      val addr: String, val pincode: String, val lines: MutableList<ImportLine>, val total: Double)
data class ImportPlan(val bills: List<ImportBill> = emptyList(), val customers: Int = 0, val products: Int = 0,
                      val lines: Int = 0, val value: Double = 0.0, val dupSerials: List<String> = emptyList(),
                      val zeroValue: Int = 0, val noBrand: Int = 0, val error: String = "")

fun readZipEntry(ctx: Context, uri: android.net.Uri, wanted: Set<String>): Map<String, ByteArray> {
    val out = HashMap<String, ByteArray>()
    try {
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            java.util.zip.ZipInputStream(java.io.BufferedInputStream(input)).use { zis ->
                var e = zis.nextEntry
                while(e != null) {
                    if(wanted.contains(e.name)) out[e.name] = zis.readBytes()
                    e = zis.nextEntry
                }
            }
        }
    } catch(e: Exception) { }
    return out
}

fun parseSharedStrings(bytes: ByteArray?): List<String> {
    val out = mutableListOf<String>()
    if(bytes == null) return out
    try {
        val p = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
        p.setInput(bytes.inputStream(), "UTF-8")
        var inSi = false; val sb = StringBuilder()
        while(p.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when(p.eventType) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> if(p.name == "si") { inSi = true; sb.setLength(0) }
                org.xmlpull.v1.XmlPullParser.TEXT -> if(inSi) sb.append(p.text)
                org.xmlpull.v1.XmlPullParser.END_TAG -> if(p.name == "si") { inSi = false; out.add(sb.toString()) }
            }
            p.next()
        }
    } catch(e: Exception) { }
    return out
}

fun readXlsxRows(ctx: Context, uri: android.net.Uri): List<List<String>> {
    val parts = readZipEntry(ctx, uri, setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml"))
    val shared = parseSharedStrings(parts["xl/sharedStrings.xml"])
    val sheet = parts["xl/worksheets/sheet1.xml"] ?: return emptyList()
    val rows = mutableListOf<List<String>>()
    try {
        val p = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
        p.setInput(sheet.inputStream(), "UTF-8")
        var row = mutableListOf<String>(); var curCol = 0; var cellType = ""
        val text = StringBuilder(); var inCell = false; var inValue = false
        while(p.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when(p.eventType) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> when(p.name) {
                    "row" -> { row = mutableListOf(); curCol = 0 }
                    "c" -> {
                        val ref = p.getAttributeValue(null, "r") ?: ""
                        cellType = p.getAttributeValue(null, "t") ?: ""
                        var colIdx = 0
                        for(ch in ref) { if(ch.isLetter()) colIdx = colIdx * 26 + (ch.uppercaseChar() - 'A' + 1) else break }
                        curCol = if(colIdx > 0) colIdx - 1 else curCol
                        text.setLength(0); inCell = true
                    }
                    "v", "t" -> inValue = true
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> if(inCell && inValue) text.append(p.text)
                org.xmlpull.v1.XmlPullParser.END_TAG -> when(p.name) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        var v = text.toString()
                        if(cellType == "s") v = shared.getOrNull(v.trim().toIntOrNull() ?: -1) ?: ""
                        while(row.size < curCol) row.add("")
                        if(row.size == curCol) row.add(v) else row[curCol] = v
                        inCell = false
                    }
                    "row" -> rows.add(row)
                }
            }
            p.next()
        }
    } catch(e: Exception) { }
    return rows
}

fun excelDate(serial: Double): String {
    val ms = Math.round(serial) * 86400000L - 2209161600000L
    return SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date(ms))
}

fun normHead(s: String): String = s.lowercase(Locale.ENGLISH).replace(" ", "").replace(".", "").replace("_", "")

fun buildImportPlan(rows: List<List<String>>): ImportPlan {
    if(rows.isEmpty()) return ImportPlan(error = "The file is empty")
    var headRow = -1
    for((i, r) in rows.withIndex()) { if(r.any { normHead(it) == "billnumber" }) { headRow = i; break } }
    if(headRow < 0) return ImportPlan(error = "No 'Bill Number' column found - this does not look like a sales register")
    val head = rows[headRow].map { normHead(it) }
    fun col(vararg names: String): Int {
        for(n in names) { val k = head.indexOf(normHead(n)); if(k >= 0) return k }
        return -1
    }
    val cBill = col("Bill Number"); val cDate = col("Date"); val cName = col("Customer Name")
    val cProd = col("Product Name"); val cMobile = col("Mobile No", "Mobile"); val cAddr = col("Address")
    val cPin = col("Pincode"); val cBrand = col("Brand"); val cClass = col("Class")
    val cValue = col("Product Value", "Value"); val cQty = col("Qty", "Quantity"); val cSerial = col("Product Srl No.", "Serial")
    if(cBill < 0 || cProd < 0 || cValue < 0) return ImportPlan(error = "Missing Bill Number, Product Name or Product Value")
    val order = LinkedHashMap<String, ImportBill>()
    val serials = HashMap<String, Int>()
    var zero = 0; var noBrand = 0
    for(i in (headRow + 1) until rows.size) {
        val r = rows[i]
        fun cell(c: Int): String = if(c >= 0 && c < r.size) r[c].trim() else ""
        val inv = cell(cBill); if(inv.isBlank()) continue
        val prod = cell(cProd); if(prod.isBlank()) continue
        val qty = cell(cQty).replace(",", "").toDoubleOrNull() ?: 1.0
        val value = cell(cValue).replace(",", "").toDoubleOrNull() ?: 0.0
        if(value <= 0.004) zero++
        val brandRaw = cell(cBrand); if(brandRaw.isBlank()) noBrand++
        val serial = cell(cSerial)
        if(serial.isNotBlank()) serials[serial] = (serials[serial] ?: 0) + 1
        val rawDate = cell(cDate)
        val dNum = rawDate.toDoubleOrNull()
        val dateStr = if(dNum != null) excelDate(dNum) else rawDate.take(10)
        val ms = try {
            SimpleDateFormat(if(dateStr.length >= 10 && dateStr[2] == '-') "dd-MM-yyyy" else "yyyy-MM-dd", Locale.ENGLISH)
                .parse(dateStr.take(10))?.time ?: System.currentTimeMillis()
        } catch(e: Exception) { System.currentTimeMillis() }
        val rate = if(qty > 0.0) value / qty else value
        val line = ImportLine(prod, brandRaw.ifBlank { "OTHER" }, cell(cClass), serial, qty, rate)
        val existing = order[inv]
        if(existing == null) order[inv] = ImportBill(inv, dateStr, ms, cell(cName), cell(cMobile), cell(cAddr), cell(cPin), mutableListOf(line), value)
        else existing.lines.add(line)
    }
    val bills = order.values.map { b -> b.copy(total = b.lines.sumOf { it.qty * it.rate }) }
    if(bills.isEmpty()) return ImportPlan(error = "No bill rows found under the header")
    return ImportPlan(bills, bills.map { it.phone }.filter { it.isNotBlank() }.distinct().size,
        bills.flatMap { it.lines }.map { it.desc }.distinct().size,
        bills.sumOf { it.lines.size }, bills.sumOf { it.total },
        serials.filter { it.value > 1 }.keys.sorted(), zero, noBrand)
}

data class ImportResult(val added: Int = 0, val skipped: Int = 0, val failed: Int = 0, val message: String = "")

fun runImport(ctx: Context, prefs: android.content.SharedPreferences, plan: ImportPlan, onProgress: (Int, Int) -> Unit): ImportResult {
    var added = 0; var skipped = 0; var failed = 0
    val seller = SellerInfo(prefs.getString("sName","")?:"",
        listOf(prefs.getString("sAddr1","")?:"", prefs.getString("sAddr2","")?:"").filter{it.isNotBlank()}.joinToString("\n"),
        prefs.getString("sPhone","")?:"", prefs.getString("sEmail","")?:"", prefs.getString("sLandmark","")?:"",
        prefs.getString("sPincode","")?:"", prefs.getString("sGst","")?:"", prefs.getString("sBank","")?:"",
        prefs.getString("sIfsc","")?:"", prefs.getString("sJuris","")?:"", prefs.getString("sUpi","")?:"",
        prefs.getString("sState","21")?:"21")
    val buyerState = prefs.getString("sState","21")?:"21"
    val seen = HashSet<String>()
    try { db(ctx).readableDatabase.rawQuery("SELECT inv FROM bills", null).use { c -> while(c.moveToNext()) seen.add(c.getString(0) ?: "") } } catch(e: Exception) { }
    var n = 0
    for(b in plan.bills) {
        n++
        if(n % 50 == 0) onProgress(n, plan.bills.size)
        if(seen.contains(b.invNo)) { skipped++; continue }
        try {
            val items = b.lines.map { InvItem(it.desc, it.serial, "", it.qty, it.rate, "pcs", 18.0, 0.0, it.brand, it.cls) }
            val buyer = BuyerInfo(b.name, b.addr, "", "", b.pincode, b.phone, "", "")
            // the register does not record how it was paid, so nothing is invented and nothing is owed
            val calc = computeBill(items, 0.0, 0.0, 0.0, 0.0, 0.0, seller.state, buyerState, false).copy(balance = 0.0)
            saveInvoiceData(ctx, b.ms, false, b.invNo, b.date, "IMPORTED", "", buyer, seller,
                0.0, 0.0, 0.0, 0.0, 0.0, "", calc, items)
            if(b.phone.isNotBlank()) upsertCustomer(ctx, buyer, b.ms)
            added++
        } catch(e: Exception) { failed++ }
    }
    onProgress(plan.bills.size, plan.bills.size)
    return ImportResult(added, skipped, failed, "Imported " + added + ", already present " + skipped + ", failed " + failed)
}

// ---------------------------------------------------------------- finance
// A financed bill is not a customer debt. The shop is owed by the lender, the loan has its own
// number, and the amount financed must equal the invoice minus what the customer paid - a
// mismatch is exactly what a lender blocks, and what turns a sale into a dispute.
data class FinanceRec(val ms: Long, val inv: String, val date: String, val buyer: String, val phone: String,
                      val lender: String, val tenure: Int, val loanId: String,
                      val downCash: Double, val downCard: Double, val downUpi: Double,
                      val financed: Double, val dbd: Double, val dbdMode: String,
                      val disbursed: Double, val status: String, val note: String, val createdMs: Long,
                      val settlementUtr: String = "", val receivedAmt: Double = 0.0, val settledDate: String = "")

fun saveFinance(ctx: Context, f: FinanceRec) {
    try {
        val cv = android.content.ContentValues()
        cv.put("ms", f.ms); cv.put("inv", f.inv); cv.put("date", f.date)
        cv.put("buyer", f.buyer); cv.put("phone", f.phone)
        cv.put("lender", f.lender); cv.put("tenure", f.tenure); cv.put("loanId", f.loanId)
        cv.put("downCash", f.downCash); cv.put("downCard", f.downCard); cv.put("downUpi", f.downUpi)
        cv.put("financed", f.financed); cv.put("dbd", f.dbd); cv.put("dbdMode", f.dbdMode)
        cv.put("disbursed", f.disbursed); cv.put("status", f.status); cv.put("note", f.note)
        cv.put("createdMs", f.createdMs)
        db(ctx).writableDatabase.insertWithOnConflict("finance", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    } catch(e: Exception) { }
}

fun loadFinance(ctx: Context, statusFilter: String = ""): List<FinanceRec> {
    val out = mutableListOf<FinanceRec>()
    try {
        clearLoadError("finance")
        // A column this build does not have is read as its default instead of failing the whole
        // query. The screen showed "0 loans" over a table of 58 because one missing column threw
        // and the catch turned that into an empty list.
        val have = tableColumns(ctx, "finance")
        fun col(n: String, def: String) = if(n in have) "IFNULL(" + n + "," + def + ")" else def
        val where = if(statusFilter.isBlank()) "" else " WHERE " + col("status", "'PENDING'") + " = ?"
        val args = if(statusFilter.isBlank()) null else arrayOf(statusFilter)
        db(ctx).readableDatabase.rawQuery(
            "SELECT " + listOf(col("ms","0"), col("inv","''"), col("date","''"), col("buyer","''"), col("phone","''"),
                col("lender","''"), col("tenure","0"), col("loanId","''"), col("downCash","0"), col("downCard","0"),
                col("downUpi","0"), col("financed","0"), col("dbd","0"), col("dbdMode","''"), col("disbursed","0"),
                col("status","'PENDING'"), col("note","''"), col("createdMs","0"), col("settlementUtr","''"),
                col("receivedAmt","0"), col("settledDate","''")).joinToString(", ") +
            " FROM finance" + where + " ORDER BY " + col("ms","0") + " DESC", args).use { c ->
            while(c.moveToNext()) out.add(FinanceRec(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                c.getString(3) ?: "", c.getString(4) ?: "", c.getString(5) ?: "", c.getInt(6), c.getString(7) ?: "",
                c.getDouble(8), c.getDouble(9), c.getDouble(10), c.getDouble(11), c.getDouble(12), c.getString(13) ?: "",
                c.getDouble(14), c.getString(15) ?: "", c.getString(16) ?: "", c.getLong(17),
                c.getString(18) ?: "", c.getDouble(19), c.getString(20) ?: ""))
        }
    } catch(e: Exception) { noteLoadError("finance", e) }
    return out
}

// The lenders a shop in India is likely to meet. Free text: anything typed is kept.
val INDIAN_LENDERS = listOf(
    "Bajaj Finserv", "HDB Financial", "IDFC First Bank", "Tata Capital", "TVS Credit",
    "Home Credit", "Chola Finance", "IIFL Finance", "Hero FinCorp", "Piramal Finance",
    "HDFC Bank Card EMI", "ICICI Bank Card EMI", "SBI Card EMI", "Axis Bank Card EMI",
    "Kotak Card EMI", "Federal Bank Card EMI", "OneCard EMI", "ShopSe", "ZestMoney"
)

// ---------------------------------------------------------------- bills browser
// A lean row: no JSON parsing, so ten thousand of them cost almost nothing to scan.
data class BillLite(val ms: Long, val inv: String, val date: String, val buyer: String,
                    val total: Double, val balance: Double, val cancelled: Boolean, val quote: Boolean,
                    val phone: String = "")

fun billsLite(ctx: Context, fromMs: Long, toMs: Long, includeCancelled: Boolean = false, includeQuotes: Boolean = false): List<BillLite> {
    val out = mutableListOf<BillLite>()
    try {
        val where = StringBuilder("WHERE ms >= ? AND ms < ?")
        if(!includeQuotes) where.append(" AND IFNULL(quote,0) = 0")
        if(!includeCancelled) where.append(" AND IFNULL(cancelled,0) = 0")
        db(ctx).readableDatabase.rawQuery(
            "SELECT ms, IFNULL(inv,''), IFNULL(date,''), IFNULL(buyer,''), IFNULL(total,0), IFNULL(balance,0), " +
            "IFNULL(cancelled,0), IFNULL(quote,0), IFNULL(bphone,'') FROM bills $where ORDER BY ms DESC",
            arrayOf(fromMs.toString(), toMs.toString())).use { c ->
            while(c.moveToNext()) out.add(BillLite(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                c.getString(3) ?: "", c.getDouble(4), c.getDouble(5), c.getInt(6) != 0, c.getInt(7) != 0,
                c.getString(8) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}

data class BillBucket(val key: String, val label: String, val bills: Int, val total: Double, val due: Double,
                      val startMs: Long, val endMs: Long)

fun monthBuckets(rows: List<BillLite>): List<BillBucket> {
    val cal = Calendar.getInstance()
    return rows.groupBy { r ->
        cal.timeInMillis = r.ms
        String.format("%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }.map { entry ->
        val parts = entry.key.split("-")
        val c = Calendar.getInstance().apply {
            set(Calendar.YEAR, parts[0].toInt()); set(Calendar.MONTH, parts[1].toInt() - 1)
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = c.timeInMillis
        c.add(Calendar.MONTH, 1)
        BillBucket(entry.key, SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).format(Date(start)),
            entry.value.size, entry.value.sumOf { it.total }, entry.value.sumOf { it.balance }, start, c.timeInMillis)
    }.sortedByDescending { it.startMs }
}

fun dayBuckets(rows: List<BillLite>): List<BillBucket> {
    val cal = Calendar.getInstance()
    return rows.groupBy { r ->
        cal.timeInMillis = r.ms
        String.format("%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
    }.map { entry ->
        val parts = entry.key.split("-")
        val c = Calendar.getInstance().apply {
            set(Calendar.YEAR, parts[0].toInt()); set(Calendar.MONTH, parts[1].toInt() - 1)
            set(Calendar.DAY_OF_MONTH, parts[2].toInt()); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = c.timeInMillis
        c.add(Calendar.DAY_OF_MONTH, 1)
        BillBucket(entry.key, SimpleDateFormat("dd-MMM  EEE", Locale.ENGLISH).format(Date(start)),
            entry.value.size, entry.value.sumOf { it.total }, entry.value.sumOf { it.balance }, start, c.timeInMillis)
    }.sortedByDescending { it.startMs }
}

data class BillDetail(val ms: Long, val inv: String, val date: String, val buyer: String, val phone: String,
                      val total: Double, val paid: Double, val balance: Double, val cash: Double, val upi: Double,
                      val card: Double, val finance: String, val items: List<Pair<String, Double>>, val cancelled: Boolean)

fun billDetail(ctx: Context, ms: Long): BillDetail? {
    return try {
        var out: BillDetail? = null
        db(ctx).readableDatabase.rawQuery(
            "SELECT inv,date,buyer,IFNULL(bphone,''),total,paid,balance,cash,upi,card,IFNULL(finance,''),IFNULL(lines,'[]'),IFNULL(cancelled,0) " +
            "FROM bills WHERE ms=?", arrayOf(ms.toString())).use { c ->
            if(c.moveToFirst()) {
                val items = mutableListOf<Pair<String, Double>>()
                try {
                    val arr = JSONArray(c.getString(11) ?: "[]")
                    for(i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val desc = o.optString("desc") + (if(o.optString("serial").isNotBlank()) "  \u00b7  " + o.optString("serial") else "")
                        items.add(desc to (o.optDouble("rate", 0.0) * o.optDouble("qty", 1.0)))
                    }
                } catch(e: Exception) { }
                out = BillDetail(ms, c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                    c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9),
                    c.getString(10) ?: "", items, c.getInt(12) != 0)
            }
        }
        out
    } catch(e: Exception) { null }
}


// ---------------------------------------------------------------- CRM
// One row per customer, with what the bills say about them. Nothing here is typed by hand:
// spend, due and the last bill all come from the bills themselves.
data class CustomerRow(val phone: String, val name: String, val addr1: String, val addr2: String,
                       val lmk: String, val pin: String, val gst: String, val state: String,
                       val bills: Int, val spend: Double, val due: Double, val lastMs: Long, val firstMs: Long,
                       val financed: Boolean = false, val spendFy: Double = 0.0)

// The financial year starts in April, so "this year" means Apr-Mar, not January.
// Which financial year the app is showing. The data never moves - only the window does - so the
// book stays whole while a shop with five years of history still opens on one year.
fun activeFy(prefs: android.content.SharedPreferences): String =
    (prefs.getString("activeFy", "") ?: "").takeIf { it.length == 5 } ?: fyLabel()

fun setActiveFy(prefs: android.content.SharedPreferences, fy: String) {
    prefs.edit().putString("activeFy", fy).apply()
}

// "26-27" -> 1 Apr 2026 .. 1 Apr 2027
fun fyRange(fy: String): Pair<Long, Long> {
    val start = (fy.take(2).toIntOrNull() ?: (Calendar.getInstance().get(Calendar.YEAR) % 100)) + 2000
    fun at(y: Int) = Calendar.getInstance().apply {
        set(Calendar.YEAR, y); set(Calendar.MONTH, Calendar.APRIL); set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return at(start) to at(start + 1)
}

// Every year the phone actually holds, newest first, read from the bills themselves.
fun availableFys(ctx: Context): List<String> {
    val lo: Long; val hi: Long
    try {
        db(ctx).readableDatabase.rawQuery("SELECT MIN(ms), MAX(ms) FROM bills", null).use { c ->
            if(c.moveToFirst()) { lo = c.getLong(0); hi = c.getLong(1) } else { lo = 0L; hi = 0L }
        }
    } catch(e: Exception) { return listOf(fyLabel()) }
    if(lo <= 0L || hi <= 0L) return listOf(fyLabel())
    fun fyStartOf(ms: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val y = c.get(Calendar.YEAR)
        return if(c.get(Calendar.MONTH) + 1 >= 4) y else y - 1
    }
    val a = fyStartOf(lo); val b = fyStartOf(hi)
    val out = mutableListOf<String>()
    var y = b
    while(y >= a) { out.add(String.format("%02d-%02d", y % 100, (y + 1) % 100)); y-- }
    return out.ifEmpty { listOf(fyLabel()) }
}

fun fyStartMs(): Long {
    val c = Calendar.getInstance()
    val year = if(c.get(Calendar.MONTH) + 1 >= 4) c.get(Calendar.YEAR) else c.get(Calendar.YEAR) - 1
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, year); set(Calendar.MONTH, Calendar.APRIL); set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

fun loadCustomerRows(ctx: Context): List<CustomerRow> {
    val out = mutableListOf<CustomerRow>()
    val fyStart = fyStartMs()
    try {
        db(ctx).readableDatabase.rawQuery("""
            SELECT c.phone, c.name, IFNULL(c.addr1,''), IFNULL(c.addr2,''), IFNULL(c.lmk,''), IFNULL(c.pin,''),
                   IFNULL(c.gst,''), IFNULL(c.state,''),
                   COUNT(b.ms), IFNULL(SUM(b.total),0), IFNULL(SUM(b.balance),0),
                   IFNULL(MAX(b.ms), c.lastMs), c.firstMs,
                   MAX(CASE WHEN IFNULL(b.finance,'') <> '' THEN 1 ELSE 0 END),
                   IFNULL(SUM(CASE WHEN b.ms >= ? THEN b.total ELSE 0 END), 0)
            FROM customers c
            LEFT JOIN bills b ON b.bphone = c.phone AND IFNULL(b.cancelled,0) = 0 AND IFNULL(b.quote,0) = 0
            GROUP BY c.phone
            ORDER BY IFNULL(MAX(b.ms), c.lastMs) DESC
        """.trimIndent(), arrayOf(fyStart.toString())).use { c ->
            while(c.moveToNext()) out.add(CustomerRow(
                c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getString(7) ?: "",
                c.getInt(8), c.getDouble(9), c.getDouble(10), c.getLong(11), c.getLong(12),
                c.getInt(13) != 0, c.getDouble(14)))
        }
    } catch(e: Exception) { }
    return out
}

// One bill, as the customer page needs it: what was bought, what was paid, how.
data class CustomerBill(val ms: Long, val inv: String, val date: String, val total: Double, val paid: Double,
                        val balance: Double, val cash: Double, val upi: Double, val card: Double,
                        val finance: String, val items: String)

fun billsForPhone(ctx: Context, phone: String): List<CustomerBill> {
    val out = mutableListOf<CustomerBill>()
    try {
        db(ctx).readableDatabase.rawQuery("""
            SELECT ms, inv, date, total, paid, balance, cash, upi, card, IFNULL(finance,''), IFNULL(lines,'[]')
            FROM bills WHERE TRIM(bphone) = ? AND IFNULL(cancelled,0) = 0 AND IFNULL(quote,0) = 0
            ORDER BY ms DESC
        """.trimIndent(), arrayOf(phone.trim())).use { c ->
            while(c.moveToNext()) {
                val linesJson = c.getString(10) ?: "[]"
                val summary = try {
                    val arr = JSONArray(linesJson)
                    val first = arr.optJSONObject(0)
                    val desc = first?.optString("desc") ?: ""
                    if(arr.length() > 1) desc + "  +" + (arr.length() - 1) else desc
                } catch(e: Exception) { "" }
                out.add(CustomerBill(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
                    c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getDouble(7),
                    c.getDouble(8), c.getString(9) ?: "", summary))
            }
        }
    } catch(e: Exception) { }
    return out
}

// Indexed search: phone by prefix, name anywhere. Capped, because a picker only
// ever needs a screenful.
fun searchCustomers(ctx: Context, query: String, limit: Int = 20): List<BuyerInfo> {
    val q = query.trim()
    if(q.isBlank()) return listOf()
    val out = mutableListOf<BuyerInfo>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT name,addr1,addr2,lmk,pin,phone,gst,state FROM customers WHERE phone LIKE ? OR name LIKE ? OR gst LIKE ? ORDER BY lastMs DESC LIMIT ?",
            arrayOf(q + "%", "%" + q + "%", "%" + q + "%", limit.toString())).use { c ->
            while(c.moveToNext()) out.add(BuyerInfo(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getString(7) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}
fun customerCount(ctx: Context): Int = try {
    db(ctx).readableDatabase.rawQuery("SELECT COUNT(*) FROM customers", null).use { if(it.moveToFirst()) it.getInt(0) else 0 }
} catch(e: Exception) { 0 }
// Build the master once from the bills already in the database.
fun migrateCustomers(ctx: Context) {
    try {
        if(customerCount(ctx) > 0) return
        db(ctx).readableDatabase.rawQuery("SELECT buyer,baddr1,baddr2,blmk,bpin,bphone,bgst,bstate,ms FROM bills WHERE bphone<>'' ORDER BY ms", null).use { c ->
            while(c.moveToNext()) {
                upsertCustomer(ctx, BuyerInfo(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                    c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getString(7) ?: ""), c.getLong(8))
            }
        }
    } catch(e: Exception) { }
}

fun loadCustomers(ctx: Context): List<BuyerInfo> {
    val out = mutableListOf<BuyerInfo>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT buyer,baddr1,baddr2,blmk,bpin,bphone,bgst,bstate FROM bills WHERE buyer<>'' AND cancelled=0 ORDER BY ms DESC", null).use { c ->
            while(c.moveToNext()) {
                val b = BuyerInfo(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                    c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getString(7) ?: "")
                if(out.none { it.name.equals(b.name, true) && it.phone == b.phone }) out.add(b)
            }
        }
    } catch(e: Exception) { }
    return out
}

data class BillHit(val rec: InvoiceRec, val pdf: String, val serial: String)
// Searches IMEI, phone, buyer name and invoice number. Bills saved before this build
// carry no phone or serial, so they only match on name and invoice number.
fun searchBills(ctx: Context, query: String): List<BillHit> {
    val q = query.trim()
    if(q.length < 2) return emptyList()
    val like = "%" + q + "%"
    val hits = mutableListOf<BillHit>()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT ms,inv,buyer,total,lines FROM bills WHERE quote=0 AND cancelled=0 AND (inv LIKE ? OR buyer LIKE ? OR bphone LIKE ? OR lines LIKE ?) ORDER BY ms DESC",
            arrayOf(like, like, like, like)).use { c ->
            while(c.moveToNext()) {
                val ms = c.getLong(0)
                var serial = ""
                try {
                    val arr = JSONArray(c.getString(4) ?: "[]")
                    for(i in 0 until arr.length()) {
                        val sv = arr.optJSONObject(i)?.optString("serial") ?: ""
                        if(sv.isNotBlank() && sv.lowercase().contains(q.lowercase())) { serial = sv; break }
                    }
                } catch(e: Exception) { }
                val rec = InvoiceRec(c.getString(1) ?: "", "", ms, c.getString(2) ?: "", "", c.getDouble(3),
                    0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, 0.0, 0.0, emptyMap())
                hits.add(BillHit(rec, "", serial))
            }
        }
    } catch(e: Exception) { }
    return hits
}
// UPI payment link the customer scans; renders to a bitmap for the PDF canvas.
fun upiLink(vpa: String, name: String, amount: Double, note: String): String {
    val pn = name.ifBlank { "PenKhata" }
    return "upi://pay?pa=" + android.net.Uri.encode(vpa) + "&pn=" + android.net.Uri.encode(pn) +
           "&am=" + String.format(Locale.ENGLISH, "%.2f", amount) + "&cu=INR&tn=" + android.net.Uri.encode(note)
}
fun qrBitmap(text: String, size: Int): Bitmap? {
    return try {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for(x in 0 until size) for(y in 0 until size) {
            bmp.setPixel(x, y, if(matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
        bmp
    } catch(e: Exception) { null }
}
fun billOutDir(ctx: Context): File = File(ctx.cacheDir, "bills")

// Rebuilds the PDF from the stored record, so no PDFs need to be kept on disk.
// A bill's file is named after its timestamp when it is written, but a restore writes
// it under the restore timestamp. Look the record up by its stored "ms" as well.
fun billJson(ctx: Context, ms: Long): JSONObject? {
    return try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT quote,inv,date,payMode,delNote,buyer,baddr1,baddr2,blmk,bpin,bphone,bgst,bstate,bd,exch,cash,upi,card,finance,seller,lines,total,taxable,cgst,sgst,igst,tax,cogs,profit,paid,balance,interState,cancelled,cancelReason FROM bills WHERE ms=?",
            arrayOf(ms.toString())).use { c ->
            if(!c.moveToFirst()) return null
            val j = JSONObject()
            j.put("ms", ms); j.put("quote", c.getInt(0) != 0); j.put("inv", c.getString(1) ?: "")
            j.put("date", c.getString(2) ?: ""); j.put("payMode", c.getString(3) ?: ""); j.put("delNote", c.getString(4) ?: "")
            j.put("buyer", c.getString(5) ?: ""); j.put("baddr1", c.getString(6) ?: ""); j.put("baddr2", c.getString(7) ?: "")
            j.put("blmk", c.getString(8) ?: ""); j.put("bpin", c.getString(9) ?: ""); j.put("bphone", c.getString(10) ?: "")
            j.put("bgst", c.getString(11) ?: ""); j.put("bstate", c.getString(12) ?: "")
            j.put("bd", c.getDouble(13)); j.put("exch", c.getDouble(14)); j.put("cash", c.getDouble(15))
            j.put("upi", c.getDouble(16)); j.put("card", c.getDouble(17)); j.put("finance", c.getString(18) ?: "")
            j.put("seller", try { JSONObject(c.getString(19) ?: "{}") } catch(e: Exception) { JSONObject() })
            j.put("lines", try { JSONArray(c.getString(20) ?: "[]") } catch(e: Exception) { JSONArray() })
            j.put("total", c.getDouble(21))
            // the accounting columns: without these a backup restored to zeros
            j.put("taxable", c.getDouble(22)); j.put("cgst", c.getDouble(23)); j.put("sgst", c.getDouble(24))
            j.put("igst", c.getDouble(25)); j.put("tax", c.getDouble(26)); j.put("cogs", c.getDouble(27))
            j.put("profit", c.getDouble(28)); j.put("paid", c.getDouble(29)); j.put("balance", c.getDouble(30))
            j.put("interState", c.getInt(31) != 0)
            j.put("cancelled", c.getInt(32) != 0); j.put("cancelReason", c.getString(33) ?: "")
            j
        }
    } catch(e: Exception) { null }
}

// A bill is a record, not a formula. A reprint must show the amounts that were charged, so the
// stored totals win over today's arithmetic - an older build, an imported file or a demo can all
// disagree with the current rules, and the customer must still see what he actually paid.
// The presentation lines are then derived from the stored figures so the page always adds up.
fun reconcileToStored(calc: BillCalc, total: Double, taxable: Double, cgst: Double, sgst: Double,
                      igst: Double, tax: Double, paid: Double, balance: Double): BillCalc {
    if(total <= 0.004) return calc                       // nothing stored: keep the computed figures
    val tx = if(taxable > 0.004) taxable else calc.taxable
    val c = cgst.coerceAtLeast(0.0); val s2 = sgst.coerceAtLeast(0.0); val ig = igst.coerceAtLeast(0.0)
    val t = if(tax > 0.004) tax else c + s2 + ig
    val gross = calc.gross                                // the sum of the line rates: unambiguous
    val disc = (gross - tx).coerceAtLeast(0.0)
    return calc.copy(
        gross = gross, itemDiscount = disc, billDiscount = 0.0,
        taxable = tx, cgst = c, sgst = s2, igst = ig, totalTax = t,
        roundOff = total - (tx + t), grand = total,
        paid = paid, balance = balance,
        interState = ig > 0.004)                          // the tax head that was actually charged
}

fun renderBill(ctx: Context, ms: Long): File? {
    val o = billJson(ctx, ms) ?: return null
    val lines = mutableListOf<InvItem>()
    o.optJSONArray("lines")?.let { arr ->
        for(i in 0 until arr.length()) {
            val l = arr.optJSONObject(i) ?: continue
            lines.add(InvItem(l.optString("desc"), l.optString("serial"), l.optString("hsn"),
                l.optDouble("qty", 1.0), l.optDouble("rate", 0.0), l.optString("unit"),
                l.optDouble("taxRate", 18.0), l.optDouble("discount", 0.0)))
        }
    }
    // bills saved before v2.1 have no line details; a blank invoice would be worse than an honest message
    if(lines.isEmpty() && o.optDouble("total", 0.0) > 0.004) return null
    val sel = o.optJSONObject("seller")
    val sellerState = sel?.optString("state") ?: ""
    val calc = reconcileToStored(computeBill(lines, o.optDouble("bd", 0.0), o.optDouble("exch", 0.0),
        o.optDouble("cash", 0.0), o.optDouble("upi", 0.0), o.optDouble("card", 0.0), sellerState, o.optString("bstate"),
        discountDivisor(ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE))),
        o.optDouble("total", 0.0), o.optDouble("taxable", 0.0), o.optDouble("cgst", 0.0), o.optDouble("sgst", 0.0),
        o.optDouble("igst", 0.0), o.optDouble("tax", 0.0), o.optDouble("paid", 0.0), o.optDouble("balance", 0.0))
    return try {
        createPdf(ctx, o.optBoolean("quote", false), o.optString("inv"), o.optString("date"),
            o.optString("payMode"), o.optString("delNote"),
            sel?.optString("name") ?: "", sel?.optString("addr") ?: "", sel?.optString("phone") ?: "", sel?.optString("email") ?: "",
            sel?.optString("landmark") ?: "", sel?.optString("pincode") ?: "", sel?.optString("gst") ?: "",
            sel?.optString("bank") ?: "", sel?.optString("ifsc") ?: "", sel?.optString("juris") ?: "",
            o.optString("buyer"), o.optString("baddr1"), o.optString("baddr2"), o.optString("blmk"), o.optString("bpin"), o.optString("bphone"),
            o.optString("bgst"), o.optString("bstate"), lines, calc, o.optString("finance"), ms,
            sel?.optString("upi") ?: "", billOutDir(ctx))
    } catch(e: Exception) { null }
}
fun viewBill(ctx: Context, ms: Long) {
    val f = renderBill(ctx, ms)
    if(f != null) openPdf(ctx, f) else Toast.makeText(ctx, "This bill has no item details stored (saved by an older version), so it cannot be rebuilt", Toast.LENGTH_LONG).show()
}
// Bills are no longer stored as PDFs; this clears any PDFs left by older builds.
fun freeStoredPdfs(ctx: Context): Int {
    var n = 0
    ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.listFiles()?.forEach { if(it.extension.equals("pdf", true) && it.delete()) n++ }
    return n
}
fun shareBillFile(ctx: Context, ms: Long) {
    val f = renderBill(ctx, ms)
    if(f != null) sharePdf(ctx, f) else Toast.makeText(ctx, "This bill has no item details stored (saved by an older version), so it cannot be rebuilt", Toast.LENGTH_LONG).show()
}
fun sharePdf(ctx: Context, f: File) {
    val uri = try {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", f)
    } catch(e: Exception) {
        Toast.makeText(ctx, "Could not prepare the PDF: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        return
    }
    try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share bill"))
    } catch(e: ActivityNotFoundException) {
        Toast.makeText(ctx, "No app can share a PDF on this phone", Toast.LENGTH_LONG).show()
    } catch(e: Exception) {
        Toast.makeText(ctx, "Could not share the file: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
    }
}
fun openBillPdf(ctx: Context, name: String) {
    val f = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), name)
    if(f.exists()) openPdf(ctx, f) else Toast.makeText(ctx, "The PDF for this bill is no longer on the phone", Toast.LENGTH_LONG).show()
}

fun loadExpenses(ctx: Context): List<Expense> {
    val out = mutableListOf<Expense>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,ms,note,amount FROM expenses ORDER BY ms", null).use { c ->
            while(c.moveToNext()) out.add(Expense(c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getDouble(3)))
        }
    } catch(e: Exception) { }
    return out
}
fun saveExpense(ctx: Context, note: String, amount: Double) {
    val ms = System.currentTimeMillis()
    val cv = android.content.ContentValues()
    cv.put("id", ms); cv.put("ms", ms); cv.put("note", note); cv.put("amount", amount)
    db(ctx).writableDatabase.insertWithOnConflict("expenses", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
fun monthRange(offset: Int): Pair<Long, Long> {
    val c = Calendar.getInstance()
    c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    c.add(Calendar.MONTH, offset)
    val start = c.timeInMillis
    c.add(Calendar.MONTH, 1)
    return start to c.timeInMillis
}
fun monthLabel(offset: Int): String {
    val c = Calendar.getInstance()
    c.set(Calendar.DAY_OF_MONTH, 1); c.add(Calendar.MONTH, offset)
    return SimpleDateFormat("MMM yyyy", Locale.ENGLISH).format(c.time)
}

// What a party owes: manual khata entries (debit - credit) plus the unpaid balance
// of their bills. A negative figure means they are in advance.
data class PartyAccount(val party: String, val manualDebit: Double, val manualCredit: Double, val billDue: Double) {
    val manual: Double get() = manualDebit - manualCredit
    val net: Double get() = manual + billDue
}
fun partyAccounts(entries: List<LedgerEntry>, invoices: List<InvoiceRec>): List<PartyAccount> {
    val names = (entries.map { it.party.trim() } + invoices.filter { it.balance > 0.004 }.map { it.buyer.trim() })
        .filter { it.isNotBlank() }.distinct()
    return names.map { name ->
        val mine = entries.filter { it.party.trim().equals(name, true) }
        PartyAccount(name,
            mine.filter { it.type == "DEBIT" }.sumOf { it.amount },
            mine.filter { it.type == "CREDIT" }.sumOf { it.amount },
            invoices.filter { it.buyer.trim().equals(name, true) }.sumOf { it.balance })
    }.sortedByDescending { it.net }
}
// Days since the oldest thing this party still owes for: an unpaid bill or a khata debit.
fun partyAgeDays(entries: List<LedgerEntry>, invoices: List<InvoiceRec>, party: String, nowMs: Long): Long {
    val mine = entries.filter { it.party.trim().equals(party, true) && it.type == "DEBIT" }
    val bills = invoices.filter { it.buyer.trim().equals(party, true) && it.balance > 0.004 }
    val oldest = (mine.map { it.id } + bills.map { it.whenMs }).filter { it > 0L }.minOrNull() ?: return 0L
    return ((nowMs - oldest) / (24L * 60L * 60L * 1000L)).coerceAtLeast(0L)
}
fun shareReminder(ctx: Context, party: String, amount: Double, firm: String) {
    val who = if(firm.isBlank()) "us" else firm
    val text = "Hello $party, your outstanding balance with $who is \u20b9" + fmt(amount) + ". Kindly clear it at your convenience. Thank you."
    try {
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        ctx.startActivity(Intent.createChooser(send, "Send reminder"))
    } catch(e: Exception) {
        Toast.makeText(ctx, "No app to send the reminder", Toast.LENGTH_SHORT).show()
    }
}

// ---------------------------------------------------------------- database
// SQLite replaces the per-file JSON store: indexed lookups, crash-safe writes and a
// single file to back up. The JSON files are imported once and left in place.
class PenDb(ctx: Context) : android.database.sqlite.SQLiteOpenHelper(ctx, "penkhata.db", null, 3) {
    override fun onCreate(db: android.database.sqlite.SQLiteDatabase) {
        db.execSQL("""CREATE TABLE bills(ms INTEGER PRIMARY KEY, quote INTEGER, inv TEXT, date TEXT, payMode TEXT, delNote TEXT,
            buyer TEXT, bgst TEXT, baddr1 TEXT, baddr2 TEXT, blmk TEXT, bpin TEXT, bphone TEXT, bstate TEXT,
            total REAL, taxable REAL, cgst REAL, sgst REAL, igst REAL, tax REAL, interState INTEGER,
            cogs REAL, profit REAL, paid REAL, balance REAL, bd REAL, exch REAL, cash REAL, upi REAL, card REAL,
            finance TEXT, seller TEXT, lines TEXT, cancelled INTEGER DEFAULT 0, cancelReason TEXT DEFAULT '',
            branch TEXT DEFAULT '', series TEXT DEFAULT '', salesman TEXT DEFAULT '', deliveryDate TEXT DEFAULT '')""")
        db.execSQL("""CREATE TABLE branches(code TEXT PRIMARY KEY, name TEXT, address TEXT, pincode TEXT, gstin TEXT,
            phone TEXT, state TEXT, series TEXT, nextSerial INTEGER DEFAULT 1)""")
        db.execSQL("""CREATE TABLE people(id INTEGER PRIMARY KEY, name TEXT, role TEXT, branch TEXT, phone TEXT, active INTEGER DEFAULT 1)""")
        db.execSQL("""CREATE TABLE brands(id INTEGER PRIMARY KEY, name TEXT UNIQUE)""")
        db.execSQL("""CREATE TABLE categories(id INTEGER PRIMARY KEY, name TEXT UNIQUE)""")
        db.execSQL("""CREATE TABLE products(id INTEGER PRIMARY KEY, brand TEXT, category TEXT, model TEXT, hsn TEXT,
            gstRate REAL DEFAULT 18, mrp REAL DEFAULT 0, warrantyMonths INTEGER DEFAULT 12, serialised INTEGER DEFAULT 1)""")
        db.execSQL("""CREATE TABLE distributors(id INTEGER PRIMARY KEY, name TEXT, gstin TEXT, phone TEXT, address TEXT,
            creditLimit REAL DEFAULT 0, creditDays INTEGER DEFAULT 0, brands TEXT DEFAULT '', active INTEGER DEFAULT 1)""")
        db.execSQL("CREATE INDEX idx_bills_inv ON bills(inv)")
        db.execSQL("CREATE INDEX idx_bills_ms ON bills(ms)")
        db.execSQL("CREATE INDEX idx_bills_buyer ON bills(buyer)")
        db.execSQL("CREATE INDEX idx_bills_phone ON bills(bphone)")
        db.execSQL("""CREATE TABLE ledger(id INTEGER PRIMARY KEY, date TEXT, party TEXT, type TEXT, amt REAL, descr TEXT)""")
        db.execSQL("CREATE INDEX idx_ledger_party ON ledger(party)")
        db.execSQL("""CREATE TABLE stock(id INTEGER PRIMARY KEY, model TEXT, imei TEXT, hsn TEXT, cost REAL, mrp REAL, qty INTEGER, supplier TEXT, addedOn TEXT, brand TEXT DEFAULT '', cls TEXT DEFAULT '')""")
        db.execSQL("CREATE INDEX idx_stock_model ON stock(model)")
        db.execSQL("""CREATE TABLE expenses(id INTEGER PRIMARY KEY, ms INTEGER, note TEXT, amount REAL)""")
        db.execSQL("""CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)""")
    }
    override fun onUpgrade(db: android.database.sqlite.SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v2: a bill can be cancelled instead of deleted, so the record survives
        if(oldVersion < 2) {
            db.execSQL("ALTER TABLE bills ADD COLUMN cancelled INTEGER DEFAULT 0")
            db.execSQL("ALTER TABLE bills ADD COLUMN cancelReason TEXT DEFAULT ''")
        }
        // v3: outlets, people, and attribution on every bill
        if(oldVersion < 3) {
            db.execSQL("ALTER TABLE bills ADD COLUMN branch TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE bills ADD COLUMN series TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE bills ADD COLUMN salesman TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE bills ADD COLUMN deliveryDate TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE stock ADD COLUMN brand TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE stock ADD COLUMN cls TEXT DEFAULT ''")
            db.execSQL("CREATE TABLE IF NOT EXISTS branches(code TEXT PRIMARY KEY, name TEXT, address TEXT, pincode TEXT, gstin TEXT, phone TEXT, state TEXT, series TEXT, nextSerial INTEGER DEFAULT 1)")
            db.execSQL("CREATE TABLE IF NOT EXISTS people(id INTEGER PRIMARY KEY, name TEXT, role TEXT, branch TEXT, phone TEXT, active INTEGER DEFAULT 1)")
        }
    }
    // Columns added in later versions are also checked on open: an install that created
    // its tables before those columns existed would otherwise fail its queries silently.
    private fun healColumns(db: android.database.sqlite.SQLiteDatabase, table: String, columns: List<Pair<String, String>>) {
        try {
            val have = mutableSetOf<String>()
            db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                while(c.moveToNext()) have.add(c.getString(1) ?: "")
            }
            for((name, type) in columns) {
                if(!have.contains(name)) db.execSQL("ALTER TABLE $table ADD COLUMN $name $type")
            }
        } catch(e: Exception) { noteLoadError("heal " + table, e) }
    }
    override fun onOpen(db: android.database.sqlite.SQLiteDatabase) {
        super.onOpen(db)
        healColumns(db, "schemes", listOf(
            "planNo" to "TEXT DEFAULT ''", "dealerShare" to "REAL DEFAULT 0", "needsImei" to "INTEGER DEFAULT 0",
            "noCombine" to "TEXT DEFAULT ''", "settleBy" to "TEXT DEFAULT 'Credit note'",
            "settlement" to "TEXT DEFAULT 'COMMERCIAL'"))
        healColumns(db, "stock", listOf("marginScheme" to "INTEGER DEFAULT 0"))
        healColumns(db, "bills", listOf("reported" to "INTEGER DEFAULT 0"))
        healColumns(db, "bills", listOf("posState" to "TEXT DEFAULT ''",
            "bPan" to "TEXT DEFAULT ''", "form97" to "INTEGER DEFAULT 0"))
        healColumns(db, "branches", listOf(
            "invCode" to "TEXT DEFAULT ''", "serialMonth" to "TEXT DEFAULT ''"))
        healColumns(db, "finance", listOf(
            "settlementUtr" to "TEXT DEFAULT ''", "receivedAmt" to "REAL DEFAULT 0", "settledDate" to "TEXT DEFAULT ''"))
        healColumns(db, "bills", listOf(
            "cancelled" to "INTEGER DEFAULT 0", "cancelReason" to "TEXT DEFAULT ''",
            "branch" to "TEXT DEFAULT ''", "series" to "TEXT DEFAULT ''",
            "salesman" to "TEXT DEFAULT ''", "deliveryDate" to "TEXT DEFAULT ''"))
        healColumns(db, "stock", listOf("brand" to "TEXT DEFAULT ''", "cls" to "TEXT DEFAULT ''", "variant" to "TEXT DEFAULT ''"))
        healColumns(db, "skus", listOf("modelId" to "INTEGER DEFAULT 0", "modelCode" to "TEXT DEFAULT ''",
            "dp" to "REAL DEFAULT 0", "mop" to "REAL DEFAULT 0",
            "cashPrice" to "REAL DEFAULT 0", "cardPrice" to "REAL DEFAULT 0", "financePrice" to "REAL DEFAULT 0"))
        healColumns(db, "grn", listOf("reversal" to "TEXT DEFAULT ''", "reversedAt" to "INTEGER DEFAULT 0"))
        try {
            safeExec(db, """CREATE TABLE IF NOT EXISTS stock_adjust(id INTEGER PRIMARY KEY AUTOINCREMENT, ms INTEGER,
                model TEXT, brand TEXT, delta INTEGER, reason TEXT, by TEXT, branch TEXT)""")
        } catch(e: Exception) { }
        try { safeExec(db, "CREATE TABLE IF NOT EXISTS models(id INTEGER PRIMARY KEY AUTOINCREMENT, brand TEXT, category TEXT, name TEXT, UNIQUE(brand, name))") } catch(e: Exception) { }
        try {
            safeExec(db, """CREATE TABLE IF NOT EXISTS purchases(ms INTEGER PRIMARY KEY, distributor TEXT, invoiceNo TEXT, date TEXT, branch TEXT,
                taxable REAL DEFAULT 0, gst REAL DEFAULT 0, total REAL DEFAULT 0, creditDays INTEGER DEFAULT 0, note TEXT DEFAULT '')""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS purchase_lines(ms INTEGER, model TEXT, brand TEXT, category TEXT, hsn TEXT,
                qty INTEGER DEFAULT 0, cost REAL DEFAULT 0, gstRate REAL DEFAULT 18, serials TEXT DEFAULT '')""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS grn(id INTEGER PRIMARY KEY AUTOINCREMENT, no TEXT, distributor TEXT,
                brand TEXT, date TEXT, docType TEXT, paperTotal REAL DEFAULT 0, taxable REAL DEFAULT 0, gst REAL DEFAULT 0,
                total REAL DEFAULT 0, creditDays INTEGER DEFAULT 30, status TEXT DEFAULT 'PENDING', branch TEXT,
                createdAt INTEGER DEFAULT 0, reversal TEXT DEFAULT '', reversedAt INTEGER DEFAULT 0)""")
            safeExec(db, "CREATE UNIQUE INDEX IF NOT EXISTS idx_grn_no ON grn(distributor, brand, no)")
            safeExec(db, """CREATE TABLE IF NOT EXISTS grn_lines(id INTEGER PRIMARY KEY AUTOINCREMENT, grnId INTEGER,
                sku TEXT, model TEXT, variant TEXT, category TEXT, hsn TEXT, gstRate REAL DEFAULT 18,
                units INTEGER DEFAULT 0, price REAL DEFAULT 0, taxable REAL DEFAULT 0, identType TEXT DEFAULT 'NONE')""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS units(id INTEGER PRIMARY KEY AUTOINCREMENT, grnId INTEGER,
                lineId INTEGER, sku TEXT, serial1 TEXT, serial2 TEXT, cost REAL DEFAULT 0, dateIn TEXT,
                status TEXT DEFAULT 'PENDING', billMs INTEGER DEFAULT 0)""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_units_serial ON units(serial1)")
            // a month of bills, one invoice, a model on the shelf: each of these is a range read
            // only if the column is indexed, otherwise the whole table is scanned every time
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_bills_ms ON bills(ms)")
            // loadCustomerRows joins on TRIM(bphone) = customers.phone. An index on the expression,
            // not on the column, is what turns that join into a lookup instead of a scan of every
            // bill for every customer. SQLite has supported expression indexes since 3.9.
            try { safeExec(db, "CREATE INDEX IF NOT EXISTS idx_bills_phone ON bills(TRIM(bphone))") } catch(e: Exception) { }
            // TRIM() in a join defeats an index. Normalise the column once, then index it plainly:
            // the customer list went from twenty-five seconds to instant on five thousand bills.
            try {
                safeExec(db, "UPDATE bills SET bphone = TRIM(bphone) WHERE bphone IS NOT NULL AND bphone <> TRIM(bphone)")
                safeExec(db, "CREATE INDEX IF NOT EXISTS idx_bills_phone_plain ON bills(bphone)")
            } catch(e: Exception) { }
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_bills_inv ON bills(inv)")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_stock_model ON stock(model)")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_stock_imei ON stock(imei)")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_ledger_date ON ledger(date)")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_claims_bill ON scheme_claims(billMs)")
            // one row per day per brand, written when the bills change, read by every report.
            // A year of heavy trading is a few thousand rows, whatever the bill count.
            safeExec(db, """CREATE TABLE IF NOT EXISTS grn_payments(id INTEGER PRIMARY KEY AUTOINCREMENT,
                grnId INTEGER DEFAULT 0, distributor TEXT DEFAULT '', ms INTEGER DEFAULT 0, amount REAL DEFAULT 0,
                mode TEXT DEFAULT 'NEFT', ref TEXT DEFAULT '', note TEXT DEFAULT '', kind TEXT DEFAULT 'CHALLAN')""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS sales_day(day TEXT, brand TEXT, units REAL DEFAULT 0,
                value REAL DEFAULT 0, cogs REAL DEFAULT 0, bills INTEGER DEFAULT 0, PRIMARY KEY(day, brand))""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_sales_day ON sales_day(day)")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_units_grn ON units(grnId)")
            safeExec(db, """CREATE TABLE IF NOT EXISTS skus(sku TEXT PRIMARY KEY, brand TEXT, category TEXT, model TEXT,
                variant TEXT, hsn TEXT, gstRate REAL DEFAULT 18, mrp REAL DEFAULT 0, identType TEXT DEFAULT 'SERIAL',
                modelId INTEGER DEFAULT 0, modelCode TEXT DEFAULT '',
                dp REAL DEFAULT 0, mop REAL DEFAULT 0, cashPrice REAL DEFAULT 0, cardPrice REAL DEFAULT 0,
                financePrice REAL DEFAULT 0)""")
            // A price is a property of time, not of a product. The columns on skus stay as a cache
            // of today's price; this table is the record of what applied on any given day.
            safeExec(db, """CREATE TABLE IF NOT EXISTS sku_price_history(
                id INTEGER PRIMARY KEY AUTOINCREMENT, sku TEXT, modelCode TEXT, brand TEXT,
                dp REAL DEFAULT 0, mop REAL DEFAULT 0, cashPrice REAL DEFAULT 0,
                cardPrice REAL DEFAULT 0, financePrice REAL DEFAULT 0,
                validFrom INTEGER DEFAULT 0, validTo INTEGER DEFAULT 0, source TEXT DEFAULT '')""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_price_hist ON sku_price_history(sku, validFrom)")
            // A GST rate is a property of time, not of a product. On 22 September 2025 air
            // conditioners, televisions and dishwashers moved from 28% to 18% in one day.
            safeExec(db, """CREATE TABLE IF NOT EXISTS hsn_tax_rates(
                id INTEGER PRIMARY KEY AUTOINCREMENT, hsn TEXT, rate REAL DEFAULT 18,
                validFrom INTEGER DEFAULT 0, validTo INTEGER DEFAULT 0, note TEXT DEFAULT '')""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_hsn_rate ON hsn_tax_rates(hsn, validFrom)")
            // the purchase document behind a margin-scheme claim: without it the claim does not hold
            safeExec(db, """CREATE TABLE IF NOT EXISTS trade_ins(
                id INTEGER PRIMARY KEY AUTOINCREMENT, imei TEXT, model TEXT, buyback REAL DEFAULT 0,
                sellerName TEXT DEFAULT '', sellerPhone TEXT DEFAULT '', condition TEXT DEFAULT '',
                declaration INTEGER DEFAULT 0, ms INTEGER DEFAULT 0, resaleMs INTEGER DEFAULT 0,
                resalePrice REAL DEFAULT 0, note TEXT DEFAULT '')""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_trade_imei ON trade_ins(imei)")
            safeExec(db, """CREATE TABLE IF NOT EXISTS credit_notes(
                id INTEGER PRIMARY KEY AUTOINCREMENT, cnNo TEXT DEFAULT '', billInv TEXT DEFAULT '',
                billMs INTEGER DEFAULT 0, date TEXT DEFAULT '', ms INTEGER DEFAULT 0,
                taxable REAL DEFAULT 0, cgst REAL DEFAULT 0, sgst REAL DEFAULT 0, igst REAL DEFAULT 0,
                tax REAL DEFAULT 0, total REAL DEFAULT 0, reason TEXT DEFAULT '', who TEXT DEFAULT '')""")
            // A posted bill does not change. Enforced in the database, not only in the screen,
            // because a rule the UI keeps is not a rule.
            safeExec(db, """CREATE TRIGGER IF NOT EXISTS trg_bills_frozen_update
                BEFORE UPDATE ON bills WHEN OLD.reported = 1
                BEGIN SELECT RAISE(ABORT, 'This bill is in a filed return. Issue a credit note instead.'); END""")
            safeExec(db, """CREATE TRIGGER IF NOT EXISTS trg_bills_frozen_delete
                BEFORE DELETE ON bills WHEN OLD.reported = 1
                BEGIN SELECT RAISE(ABORT, 'This bill is in a filed return and cannot be deleted.'); END""")
            // Rule 56. Nothing writes to this but the audit() helper, and nothing deletes from it.
            safeExec(db, """CREATE TABLE IF NOT EXISTS audit_log(
                id INTEGER PRIMARY KEY AUTOINCREMENT, ms INTEGER DEFAULT 0, who TEXT DEFAULT '',
                action TEXT DEFAULT '', tbl TEXT DEFAULT '', kkey TEXT DEFAULT '',
                before TEXT DEFAULT '', after TEXT DEFAULT '')""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_audit_ms ON audit_log(ms)")
            safeExec(db, """CREATE TABLE IF NOT EXISTS warranty_claims(
                id INTEGER PRIMARY KEY AUTOINCREMENT, outSerial TEXT DEFAULT '', outModel TEXT DEFAULT '',
                inSerial TEXT DEFAULT '', inModel TEXT DEFAULT '', brand TEXT DEFAULT '',
                customerName TEXT DEFAULT '', customerPhone TEXT DEFAULT '', claimNo TEXT DEFAULT '',
                ms INTEGER DEFAULT 0, replenished INTEGER DEFAULT 0, note TEXT DEFAULT '')""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS dist_brands(distributor TEXT, brand TEXT, categories TEXT,
                PRIMARY KEY(distributor, brand))""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS settlements(utr TEXT PRIMARY KEY, bank TEXT DEFAULT '',
                date TEXT DEFAULT '', amount REAL DEFAULT 0, mode TEXT DEFAULT 'SINGLE', note TEXT DEFAULT '',
                createdMs INTEGER DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS schemes(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT,
                brand TEXT DEFAULT '', kind TEXT DEFAULT 'SLAB', scope TEXT DEFAULT '', fromMs INTEGER DEFAULT 0,
                toMs INTEGER DEFAULT 0, perUnit REAL DEFAULT 0, targetQty REAL DEFAULT 0, targetAmt REAL DEFAULT 0,
                companyShare REAL DEFAULT 0, claimByMs INTEGER DEFAULT 0, claimedAmt REAL DEFAULT 0,
                status TEXT DEFAULT 'OPEN', note TEXT DEFAULT '',
                planNo TEXT DEFAULT '', dealerShare REAL DEFAULT 0, needsImei INTEGER DEFAULT 0,
                noCombine TEXT DEFAULT '', settleBy TEXT DEFAULT 'Credit note',
                settlement TEXT DEFAULT 'COMMERCIAL')""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS scheme_slabs(id INTEGER PRIMARY KEY AUTOINCREMENT,
                schemeId INTEGER, fromQty REAL DEFAULT 0, toQty REAL DEFAULT 0, perUnit REAL DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS scheme_models(id INTEGER PRIMARY KEY AUTOINCREMENT,
                schemeId INTEGER, modelCode TEXT DEFAULT '', modelName TEXT DEFAULT '', perUnit REAL DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS price_drops(id INTEGER PRIMARY KEY AUTOINCREMENT, sku TEXT DEFAULT '',
                model TEXT DEFAULT '', oldDp REAL DEFAULT 0, newDp REAL DEFAULT 0, effectiveMs INTEGER DEFAULT 0,
                heldUnits REAL DEFAULT 0, claimAmt REAL DEFAULT 0, note TEXT DEFAULT '', createdMs INTEGER DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS scheme_claims(id INTEGER PRIMARY KEY AUTOINCREMENT,
                schemeId INTEGER, billMs INTEGER, inv TEXT DEFAULT '', day TEXT DEFAULT '', modelCode TEXT DEFAULT '',
                imei TEXT DEFAULT '', qty REAL DEFAULT 0, amount REAL DEFAULT 0, status TEXT DEFAULT 'ELIGIBLE',
                note TEXT DEFAULT '', createdMs INTEGER DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS finance(ms INTEGER PRIMARY KEY, inv TEXT, date TEXT, buyer TEXT,
                phone TEXT, lender TEXT, tenure INTEGER DEFAULT 0, loanId TEXT, downCash REAL DEFAULT 0,
                downCard REAL DEFAULT 0, downUpi REAL DEFAULT 0, financed REAL DEFAULT 0, dbd REAL DEFAULT 0,
                dbdMode TEXT DEFAULT '', disbursed REAL DEFAULT 0, status TEXT DEFAULT 'PENDING', note TEXT DEFAULT '',
                createdMs INTEGER DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS customers(phone TEXT PRIMARY KEY, name TEXT, addr1 TEXT, addr2 TEXT,
                lmk TEXT, pin TEXT, gst TEXT, state TEXT, firstMs INTEGER DEFAULT 0, lastMs INTEGER DEFAULT 0, bills INTEGER DEFAULT 0)""")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_cust_name ON customers(name)")
            safeExec(db, "CREATE INDEX IF NOT EXISTS idx_customers_last ON customers(lastMs)")
            safeExec(db, """CREATE TABLE IF NOT EXISTS audits(ms INTEGER PRIMARY KEY, date TEXT, branch TEXT, countedBy TEXT,
                note TEXT DEFAULT '', bookUnits INTEGER DEFAULT 0, countedUnits INTEGER DEFAULT 0,
                varianceUnits INTEGER DEFAULT 0, bookValue REAL DEFAULT 0, varianceValue REAL DEFAULT 0)""")
            safeExec(db, """CREATE TABLE IF NOT EXISTS audit_lines(ms INTEGER, stockId INTEGER, model TEXT, brand TEXT,
                bookQty INTEGER DEFAULT 0, countedQty INTEGER DEFAULT 0, cost REAL DEFAULT 0, missingSerials TEXT DEFAULT '')""")
        } catch(e: Exception) { }
    }
    override fun onConfigure(db: android.database.sqlite.SQLiteDatabase) {
        try {
            db.enableWriteAheadLogging()
            db.rawQuery("PRAGMA busy_timeout=5000", null).use { it.moveToFirst() }
        } catch(e: Exception) { }
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }
}

// One database helper per process. Creating a helper per call meant several
// connections: a restore held the write lock on one while a screen read on
// another, and SQLite answered SQLITE_BUSY (code 5) - which crashed the restore.
private var dbInstance: PenDb? = null
fun db(ctx: Context): PenDb {
    val existing = dbInstance
    if(existing != null) return existing
    return synchronized(PenDb::class.java) {
        dbInstance ?: PenDb(ctx.applicationContext).also { dbInstance = it }
    }
}

fun countRows(ctx: Context, table: String): Int {
    return try { db(ctx).readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { if(it.moveToFirst()) it.getInt(0) else 0 } } catch(e: Exception) { 0 }
}

// One-time move of the JSON files into the database. Safe to run twice: it only
// runs when the table is empty, and it never deletes the JSON.
fun importJsonIfNeeded(ctx: Context) {
    val p = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val d = db(ctx)
    val w = d.writableDatabase
    w.beginTransaction()
    try {
        if(countRows(ctx, "bills") == 0) {
            ctx.filesDir.listFiles()?.filter { it.name.startsWith("inv_") }?.forEach { f ->
                val o = try { JSONObject(f.readText()) } catch(e: Exception) { null } ?: return@forEach
                val ms = if(o.has("ms")) o.optLong("ms") else (Regex("\\d+").find(f.name.removePrefix("inv_"))?.value?.toLongOrNull() ?: 0L)
                val cv = android.content.ContentValues()
                cv.put("ms", ms); cv.put("quote", if(o.optBoolean("quote", false)) 1 else 0)
                cv.put("inv", o.optString("inv")); cv.put("date", o.optString("date"))
                cv.put("payMode", o.optString("payMode")); cv.put("delNote", o.optString("delNote"))
                cv.put("buyer", o.optString("buyer")); cv.put("bgst", o.optString("bgst"))
                cv.put("baddr1", o.optString("baddr1")); cv.put("baddr2", o.optString("baddr2"))
                cv.put("blmk", o.optString("blmk")); cv.put("bpin", o.optString("bpin"))
                cv.put("bphone", o.optString("bphone")); cv.put("bstate", o.optString("bstate"))
                cv.put("total", o.optDouble("total", 0.0)); cv.put("taxable", o.optDouble("taxable", 0.0))
                cv.put("cgst", o.optDouble("cgst", 0.0)); cv.put("sgst", o.optDouble("sgst", 0.0))
                cv.put("igst", o.optDouble("igst", 0.0)); cv.put("tax", o.optDouble("tax", 0.0))
                cv.put("interState", if(o.optBoolean("interState", false)) 1 else 0)
                cv.put("cogs", o.optDouble("cogs", 0.0)); cv.put("profit", o.optDouble("profit", 0.0))
                cv.put("paid", o.optDouble("paid", 0.0)); cv.put("balance", o.optDouble("balance", 0.0))
                cv.put("bd", o.optDouble("bd", 0.0)); cv.put("exch", o.optDouble("exch", 0.0))
                cv.put("cash", o.optDouble("cash", 0.0)); cv.put("upi", o.optDouble("upi", 0.0)); cv.put("card", o.optDouble("card", 0.0))
                cv.put("finance", o.optString("finance")); cv.put("seller", o.optJSONObject("seller")?.toString() ?: "")
                cv.put("lines", o.optJSONArray("lines")?.toString() ?: "[]")
                w.insertWithOnConflict("bills", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        if(countRows(ctx, "ledger") == 0) {
            ctx.filesDir.listFiles()?.filter { it.name.startsWith("led_") }?.forEach { f ->
                val o = try { JSONObject(f.readText()) } catch(e: Exception) { null } ?: return@forEach
                val id = if(o.has("id")) o.optLong("id") else (Regex("\\d+").find(f.name.removePrefix("led_"))?.value?.toLongOrNull() ?: 0L)
                val cv = android.content.ContentValues()
                cv.put("id", id); cv.put("date", o.optString("date")); cv.put("party", o.optString("party"))
                cv.put("type", o.optString("type")); cv.put("amt", o.optDouble("amt", 0.0)); cv.put("descr", o.optString("desc"))
                w.insertWithOnConflict("ledger", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        if(countRows(ctx, "stock") == 0) {
            val arr = try { JSONArray(File(ctx.filesDir, "stock.json").readText()) } catch(e: Exception) { JSONArray() }
            for(i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cv = android.content.ContentValues()
                cv.put("id", o.optLong("id")); cv.put("model", o.optString("model")); cv.put("imei", o.optString("imei"))
                cv.put("hsn", o.optString("hsn")); cv.put("cost", o.optDouble("cost", 0.0)); cv.put("mrp", o.optDouble("mrp", 0.0))
                cv.put("qty", o.optInt("qty", 0)); cv.put("supplier", o.optString("supplier")); cv.put("addedOn", o.optString("addedOn"))
                w.insertWithOnConflict("stock", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        if(countRows(ctx, "expenses") == 0) {
            ctx.filesDir.listFiles()?.filter { it.name.startsWith("exp_") }?.forEach { f ->
                val o = try { JSONObject(f.readText()) } catch(e: Exception) { null } ?: return@forEach
                val cv = android.content.ContentValues()
                cv.put("id", o.optLong("id")); cv.put("ms", o.optLong("ms")); cv.put("note", o.optString("note"))
                cv.put("amount", o.optDouble("amount", 0.0))
                w.insertWithOnConflict("expenses", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        w.setTransactionSuccessful()
        p.edit().putBoolean("dbImported", true).apply()
    } catch(e: Exception) {
        // leave the flag unset so the import is retried on the next launch
    } finally {
        w.endTransaction()
    }
}

fun loadStock(ctx: Context): List<StockEntry> {
    val out = mutableListOf<StockEntry>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,model,imei,hsn,cost,mrp,qty,supplier,addedOn,brand,cls,variant FROM stock ORDER BY model", null).use { c ->
            while(c.moveToNext()) out.add(StockEntry(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                c.getDouble(4), c.getDouble(5), c.getInt(6), c.getString(7) ?: "", c.getString(8) ?: "",
                c.getString(9) ?: "", c.getString(10) ?: "", c.getString(11) ?: ""))
        }
    } catch(e: Exception) { }
    return out
}
fun saveStock(ctx: Context, list: List<StockEntry>) {
    // what is about to disappear, captured before it does
    try {
        val have = HashMap<Long, String>()
        db(ctx).readableDatabase.rawQuery("SELECT id,IFNULL(model,''),IFNULL(imei,''),IFNULL(qty,0) FROM stock", null).use { c ->
            while(c.moveToNext()) have[c.getLong(0)] = (c.getString(1) ?: "") + " | " + (c.getString(2) ?: "") + " | qty " + c.getInt(3)
        }
        val keep = list.map { it.id }.toSet()
        for((id, desc) in have) if(!keep.contains(id)) audit(ctx, "DELETE", "stock", id.toString(), desc, "")
    } catch(e: Exception) { noteLoadError("stock audit", e) }
    val w = db(ctx).writableDatabase
    w.beginTransaction()
    try {
        w.delete("stock", null, null)
        for(e in list) {
            val cv = android.content.ContentValues()
            cv.put("id", e.id); cv.put("model", e.model); cv.put("imei", e.imei); cv.put("hsn", e.hsn)
            cv.put("cost", e.cost); cv.put("mrp", e.mrp); cv.put("qty", e.qty); cv.put("supplier", e.supplier); cv.put("addedOn", e.addedOn)
            cv.put("brand", e.brand); cv.put("cls", e.cls); cv.put("variant", e.variant)
            w.insertWithOnConflict("stock", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        }
        w.setTransactionSuccessful()
    } finally { w.endTransaction() }
}
// Purchase cost of a sold item: matched on IMEI first, then on model name. 0 when unknown.
// Scanning or typing a full IMEI should bring the whole stock line with it.
fun findStockByImei(list: List<StockEntry>, imei: String): StockEntry? {
    val q = imei.trim()
    if(q.length < 10) return null
    return list.firstOrNull { it.imeiList().contains(q) }
}
// Typing a known phone number fills the rest of the buyer from their last bill.
fun findCustomerByPhone(list: List<BuyerInfo>, phone: String): BuyerInfo? {
    val q = phone.trim()
    if(q.length < 10) return null
    return list.firstOrNull { it.phone.trim() == q }
}
fun stockCostFor(list: List<StockEntry>, item: InvItem): Double {
    list.firstOrNull { it.imeiList().contains(item.serial) }?.let { return it.cost }
    list.firstOrNull { it.model.isNotBlank() && item.desc.lowercase().contains(it.model.lowercase()) }?.let { return it.cost }
    return 0.0
}
// Takes sold quantities out of stock. Unknown items are left alone rather than guessed at.
fun deductStock(ctx: Context, items: List<InvItem>) {
    val list = loadStock(ctx).toMutableList()
    var changed = false
    for(item in items) {
        val sold = item.qty.toInt().coerceAtLeast(0)
        if(sold == 0) continue
        val byImei = list.indexOfFirst { it.imeiList().contains(item.serial) }
        if(byImei >= 0) {
            // the exact handset leaves stock: drop its IMEI and one unit
            val e = list[byImei]
            list[byImei] = e.copy(imei = e.imeiList().filter { it != item.serial }.joinToString("\n"),
                                  qty = (e.qty - 1).coerceAtLeast(0))
            changed = true
        } else {
            val idx = list.indexOfFirst { it.model.isNotBlank() && item.desc.lowercase().contains(it.model.lowercase()) }
            if(idx >= 0) {
                list[idx] = list[idx].copy(qty = (list[idx].qty - sold).coerceAtLeast(0))
                changed = true
            }
        }
    }
    if(changed) saveStock(ctx, list)
}
// Clears transactions but keeps every setting, so the shop can start a new period
// without re-typing the outlet details.
fun wipeTransactions(ctx: Context): Int {
    // clear the database tables too, otherwise reports would still see deleted bills
    try {
        val w = db(ctx).writableDatabase
        for(t in listOf("bills", "ledger", "stock", "expenses")) w.delete(t, null, null)
    } catch(e: Exception) { }
    var n = 0
    ctx.filesDir.listFiles()?.forEach { f ->
        if(f.name.startsWith("inv_") || f.name.startsWith("led_") || f.name.startsWith("exp_") || f.name == "stock.json") {
            if(f.delete()) n++
        }
    }
    ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.listFiles()?.forEach { if(it.delete()) n++ }
    return n
}
fun wipeEverything(ctx: Context): Int {
    val n = wipeTransactions(ctx)
    ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE).edit().clear().apply()
    return n
}

// Everything needed to stand the app up on a fresh install: all settings, plus the
// invoice and ledger records so the GST tab is not empty after a restore.
// The PIN is deliberately left out of the file.
fun backupJson(ctx: Context): String {
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val settings = JSONObject()
    for((k, v) in prefs.all) { if(k != "appPin" && v != null) settings.put(k, v) }
    val invoices = JSONArray(); val ledger = JSONArray(); val expenses = JSONArray(); val stockArr = JSONArray()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT ms FROM bills ORDER BY ms", null).use { c ->
            while(c.moveToNext()) billJson(ctx, c.getLong(0))?.let { invoices.put(it) }
        }
    } catch(e: Exception) { }
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,date,party,type,amt,descr FROM ledger ORDER BY id", null).use { c ->
            while(c.moveToNext()) {
                val o = JSONObject()
                o.put("id", c.getLong(0)); o.put("date", c.getString(1) ?: ""); o.put("party", c.getString(2) ?: "")
                o.put("type", c.getString(3) ?: ""); o.put("amt", c.getDouble(4)); o.put("desc", c.getString(5) ?: "")
                ledger.put(o)
            }
        }
    } catch(e: Exception) { }
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,ms,note,amount FROM expenses ORDER BY ms", null).use { c ->
            while(c.moveToNext()) {
                val o = JSONObject()
                o.put("id", c.getLong(0)); o.put("ms", c.getLong(1)); o.put("note", c.getString(2) ?: ""); o.put("amount", c.getDouble(3))
                expenses.put(o)
            }
        }
    } catch(e: Exception) { }
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,model,imei,hsn,cost,mrp,qty,supplier,addedOn FROM stock", null).use { c ->
            while(c.moveToNext()) {
                val o = JSONObject()
                o.put("id", c.getLong(0)); o.put("model", c.getString(1) ?: ""); o.put("imei", c.getString(2) ?: "")
                o.put("hsn", c.getString(3) ?: ""); o.put("cost", c.getDouble(4)); o.put("mrp", c.getDouble(5))
                o.put("qty", c.getInt(6)); o.put("supplier", c.getString(7) ?: ""); o.put("addedOn", c.getString(8) ?: "")
                stockArr.put(o)
            }
        }
    } catch(e: Exception) { }
    val root = JSONObject()
    root.put("type", "penkhata-backup")
    root.put("format", 1)
    root.put("savedAt", Date().toString())
    root.put("settings", settings)
    root.put("invoices", invoices)
    root.put("ledger", ledger)
    root.put("expenses", expenses)
    root.put("stock", stockArr)
    // everything a shop cannot type again by hand
    for((table, cols) in BACKUP_TABLES) {
        try { root.put(table, dumpTable(ctx, table, cols)) } catch(e: Exception) { }
    }
    // the customer master is the shop's own list; it must survive a restore
    val custArr = JSONArray()
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT phone,name,addr1,addr2,lmk,pin,gst,state,firstMs,lastMs,bills FROM customers", null).use { c ->
            while(c.moveToNext()) {
                val o = JSONObject()
                o.put("phone", c.getString(0) ?: ""); o.put("name", c.getString(1) ?: "")
                o.put("addr1", c.getString(2) ?: ""); o.put("addr2", c.getString(3) ?: "")
                o.put("lmk", c.getString(4) ?: ""); o.put("pin", c.getString(5) ?: "")
                o.put("gst", c.getString(6) ?: ""); o.put("state", c.getString(7) ?: "")
                o.put("firstMs", c.getLong(8)); o.put("lastMs", c.getLong(9)); o.put("bills", c.getInt(10))
                custArr.put(o)
            }
        }
    } catch(e: Exception) { }
    root.put("customers", custArr)
    return root.toString(2)
}

// Backup is a zip: backup.json plus every generated PDF, so a restore brings the
// bills back into the Files tab, not just the settings.
// Written every time the app is closed, so an accidental exit never costs data.
// Keeps the newest three and lives in the app's Documents folder.
fun autoBackupFiles(ctx: Context): List<File> {
    val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "auto-backups")
    // autoReload is only a recomposition key; the files are read fresh each time
    return try { dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList() } catch(e: Exception) { emptyList() }
}
fun fileSizeLabel(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> String.format("%.1f KB", bytes / 1024.0)
    else -> bytes.toString() + " B"
}
fun autoBackup(ctx: Context): File? {
    return try {
        val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "auto-backups").apply { mkdirs() }
        val f = File(dir, "auto-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ENGLISH).format(Date()) + ".zip")
        FileOutputStream(f).use { backupZip(ctx, it) }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(7)?.forEach { it.delete() }
        try {
            ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE).edit()
                .putLong("lastAutoBackupMs", System.currentTimeMillis()).apply()
        } catch(e: Exception) { }
        f
    } catch(e: Exception) { null }
}

// ---------------------------------------------------------------- xlsx export
// XLSX is a zip of XML. Writing it by hand keeps Apache POI (several MB) out of the app.
fun xmlEscape(v: String): String = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
fun colName(i: Int): String { var n = i + 1; var out = ""; while(n > 0) { val r = (n - 1) % 26; out = ('A' + r) + out; n = (n - 1) / 26 }; return out }
fun sheetXml(rows: List<List<String>>): String {
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
    sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
    rows.forEachIndexed { r, row ->
        sb.append("<row r=\"${r+1}\">")
        row.forEachIndexed { c, v ->
            if(v.isNotBlank()) sb.append("<c r=\"${colName(c)}${r+1}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xmlEscape(v)}</t></is></c>")
        }
        sb.append("</row>")
    }
    sb.append("</sheetData></worksheet>")
    return sb.toString()
}
fun xlsxBytes(sheets: List<Pair<String, List<List<String>>>>): ByteArray {
    val bos = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(bos).use { z ->
        fun put(name: String, content: String) {
            z.putNextEntry(java.util.zip.ZipEntry(name)); z.write(content.toByteArray(Charsets.UTF_8)); z.closeEntry()
        }
        val ct = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        ct.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        ct.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        ct.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        ct.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        sheets.forEachIndexed { i, _ ->
            ct.append("<Override PartName=\"/xl/worksheets/sheet${i+1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        ct.append("</Types>")
        put("[Content_Types].xml", ct.toString())
        put("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
        val wb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>")
        sheets.forEachIndexed { i, sh -> wb.append("<sheet name=\"${xmlEscape(sh.first.take(28))}\" sheetId=\"${i+1}\" r:id=\"rId${i+1}\"/>") }
        wb.append("</sheets></workbook>")
        put("xl/workbook.xml", wb.toString())
        val rels = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        sheets.forEachIndexed { i, _ -> rels.append("<Relationship Id=\"rId${i+1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${i+1}.xml\"/>") }
        rels.append("</Relationships>")
        put("xl/_rels/workbook.xml.rels", rels.toString())
        sheets.forEachIndexed { i, sh -> put("xl/worksheets/sheet${i+1}.xml", sheetXml(sh.second)) }
    }
    return bos.toByteArray()
}

// The Installation Register: one row per item sold, in the column order brand
// claim teams ask for. This is the sheet the shop files, not a generic export.
fun buildRegisterXlsx(ctx: Context, startMs: Long, endMs: Long): ByteArray {
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val branch = loadBranches(ctx).firstOrNull { it.code == activeBranchCode(prefs) } ?: loadBranches(ctx).firstOrNull()
    val salesmanPhone = loadPeople(ctx).associate { it.name to it.phone }
    val rows = mutableListOf<List<String>>()
    rows.add(listOf(prefs.getString("sName", "") ?: ""))
    rows.add(listOf("REGD OFFICE : " + (prefs.getString("sAddr1", "") ?: "")))
    rows.add(listOf("Branch : " + (branch?.code ?: "") + (if((branch?.gstin ?: "").isBlank()) "" else " (GSTIN : " + branch!!.gstin + ")")))
    rows.add(listOf("BRANCH ADDRESS : " + (branch?.address ?: "")))
    rows.add(listOf("Installation Register"))
    val fmtD = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
    rows.add(listOf("Period : " + fmtD.format(Date(startMs)) + " To " + fmtD.format(Date(endMs - 1)) + " (Financial Year : " + fyLabel() + ")"))
    rows.add(listOf("Sl.","Branch","Date","Bill Number","Product Name","Customer Name","Address","Pincode","District",
        "Delivery Address","Near Location","Mobile No","Phone","Delivery Dt","Remarks","Brand","Class","Salesman",
        "Salesman MobNo","Product Value","Qty","Product Srl No."))
    var sl = 0
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT inv,date,buyer,baddr1,baddr2,bpin,bstate,blmk,bphone,branch,salesman,deliveryDate,cancelReason,lines FROM bills " +
            "WHERE quote=0 AND cancelled=0 AND ms>=? AND ms<? ORDER BY ms",
            arrayOf(startMs.toString(), endMs.toString())).use { c ->
            while(c.moveToNext()) {
                val addr = listOf(c.getString(3) ?: "", c.getString(4) ?: "").filter { it.isNotBlank() }.joinToString(", ")
                val arr = try { JSONArray(c.getString(13) ?: "[]") } catch(e: Exception) { JSONArray() }
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val qty = o.optDouble("qty", 1.0)
                    val value = o.optDouble("taxable", 0.0) + o.optDouble("tax", 0.0)
                    val salesman = c.getString(10) ?: ""
                    sl++
                    rows.add(listOf(sl.toString(), c.getString(9) ?: "", c.getString(1) ?: "", c.getString(0) ?: "",
                        o.optString("desc"), c.getString(2) ?: "", addr, c.getString(5) ?: "", c.getString(6) ?: "",
                        addr, c.getString(7) ?: "", c.getString(8) ?: "", c.getString(8) ?: "",
                        c.getString(11) ?: "", c.getString(12) ?: "",
                        o.optString("brand"), o.optString("cls"), salesman, salesmanPhone[salesman] ?: "",
                        fmt(value), if(qty == qty.toLong().toDouble()) qty.toLong().toString() else fmt(qty), o.optString("serial")))
                }
            }
        }
    } catch(e: Exception) { }
    return xlsxBytes(listOf("Register" to rows))
}

// Brand-wise sales for a period: what each brand actually did.
fun brandSales(ctx: Context, startMs: Long, endMs: Long): List<Triple<String, Double, Double>> {
    val map = mutableMapOf<String, Pair<Double, Double>>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT lines FROM bills WHERE quote=0 AND cancelled=0 AND ms>=? AND ms<?",
            arrayOf(startMs.toString(), endMs.toString())).use { c ->
            while(c.moveToNext()) {
                val arr = try { JSONArray(c.getString(0) ?: "[]") } catch(e: Exception) { JSONArray() }
                for(i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val b = o.optString("brand").ifBlank { "UNBRANDED" }
                    val val0 = o.optDouble("taxable", 0.0) + o.optDouble("tax", 0.0)
                    val cur = map[b] ?: (0.0 to 0.0)
                    map[b] = (cur.first + val0) to (cur.second + o.optDouble("qty", 0.0))
                }
            }
        }
    } catch(e: Exception) { }
    return map.entries.map { Triple(it.key, it.value.first, it.value.second) }.sortedByDescending { it.second }
}

// The same data as the backup, in a workbook you can open and read yourself.
// CSV for a spreadsheet or an accountant. Fields with commas, quotes or newlines
// are quoted, with inner quotes doubled.
fun csvField(v: String): String {
    return if(v.contains(',') || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v
}
fun csvRow(cells: List<String>): String = cells.joinToString(",") { csvField(it) } + "\r\n"
fun exportCsvBills(ctx: Context, startMs: Long, endMs: Long): String {
    val sb = StringBuilder()
    sb.append(csvRow(listOf("Invoice","Date","Buyer","Phone","GSTIN","State","Taxable","CGST","SGST","IGST","Total","Paid","Balance","Cost","Profit")))
    try {
        db(ctx).readableDatabase.rawQuery(
            "SELECT inv,date,buyer,bphone,bgst,bstate,taxable,cgst,sgst,igst,total,paid,balance,cogs,profit FROM bills WHERE quote=0 AND ms>=? AND ms<? ORDER BY ms",
            arrayOf(startMs.toString(), endMs.toString())).use { c ->
            while(c.moveToNext()) {
                val cells = mutableListOf<String>()
                for(i in 0..4) cells.add(c.getString(i) ?: "")
                for(i in 5..14) cells.add(fmt(c.getDouble(i)))
                sb.append(csvRow(cells))
            }
        }
    } catch(e: Exception) { }
    return sb.toString()
}
fun exportWorkbook(ctx: Context): ByteArray {
    val inv = mutableListOf(listOf("Invoice","Date","Buyer","Phone","GSTIN","State","Taxable","CGST","SGST","IGST","Total","Paid","Balance","Profit"))
    val lines = mutableListOf(listOf("Invoice","Description","Serial/IMEI","HSN","Qty","Rate","GST %","Taxable","Tax"))
    val led = mutableListOf(listOf("Date","Party","Type","Amount","Note"))
    val stk = mutableListOf(listOf("Model","IMEI","HSN","Cost","MRP","Qty","Supplier"))
    val exp = mutableListOf(listOf("Date","Note","Amount"))
    val set = mutableListOf(listOf("Setting","Value"))
    try {
        db(ctx).readableDatabase.rawQuery("SELECT ms,inv,date,buyer,bphone,bgst,bstate,taxable,cgst,sgst,igst,total,paid,balance,profit,lines FROM bills ORDER BY ms", null).use { c ->
            while(c.moveToNext()) {
                inv.add(listOf(c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4) ?: "", c.getString(5) ?: "",
                    c.getString(6) ?: "", fmt(c.getDouble(7)), fmt(c.getDouble(8)), fmt(c.getDouble(9)), fmt(c.getDouble(10)),
                    fmt(c.getDouble(11)), fmt(c.getDouble(12)), fmt(c.getDouble(13)), fmt(c.getDouble(14))))
                try {
                    val arr = JSONArray(c.getString(15) ?: "[]")
                    for(i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        lines.add(listOf(c.getString(1) ?: "", o.optString("desc"), o.optString("serial"), o.optString("hsn"),
                            qtyText(o.optDouble("qty", 0.0)), fmt(o.optDouble("rate", 0.0)), fmt(o.optDouble("taxRate", 0.0)),
                            fmt(o.optDouble("taxable", 0.0)), fmt(o.optDouble("tax", 0.0))))
                    }
                } catch(e: Exception) { }
            }
        }
        db(ctx).readableDatabase.rawQuery("SELECT date,party,type,amt,descr FROM ledger ORDER BY id", null).use { c ->
            while(c.moveToNext()) led.add(listOf(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "", fmt(c.getDouble(3)), c.getString(4) ?: ""))
        }
        db(ctx).readableDatabase.rawQuery("SELECT model,imei,hsn,cost,mrp,qty,supplier FROM stock ORDER BY model", null).use { c ->
            while(c.moveToNext()) stk.add(listOf(c.getString(0) ?: "", (c.getString(1) ?: "").replace("\n", ", "), c.getString(2) ?: "",
                fmt(c.getDouble(3)), fmt(c.getDouble(4)), c.getInt(5).toString(), c.getString(6) ?: ""))
        }
        db(ctx).readableDatabase.rawQuery("SELECT ms,note,amount FROM expenses ORDER BY ms", null).use { c ->
            while(c.moveToNext()) exp.add(listOf(SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(c.getLong(0))), c.getString(1) ?: "", fmt(c.getDouble(2))))
        }
    } catch(e: Exception) { }
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    for(k in prefs.all.keys.sorted()) {
        if(k == "appPin") continue
        set.add(listOf(k, prefs.all[k]?.toString() ?: ""))
    }
    return xlsxBytes(listOf("Invoices" to inv, "Invoice Lines" to lines, "Ledger" to led, "Stock" to stk, "Expenses" to exp, "Settings" to set))
}

// ---------------------------------------------------------------- encryption
// AES-256-GCM with a PBKDF2 key. Header: "PKH1" + salt(16) + iv(12) + ciphertext.
fun encryptBytes(data: ByteArray, password: String): ByteArray {
    val salt = ByteArray(16); java.security.SecureRandom().nextBytes(salt)
    val iv = ByteArray(12); java.security.SecureRandom().nextBytes(iv)
    val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 120000, 256)
    val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
    val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key.encoded, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
    val out = java.io.ByteArrayOutputStream()
    out.write("PKH1".toByteArray()); out.write(salt); out.write(iv); out.write(cipher.doFinal(data))
    return out.toByteArray()
}
fun isEncryptedBackup(data: ByteArray): Boolean =
    data.size > 32 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte() && data[2] == 'H'.code.toByte() && data[3] == '1'.code.toByte()
fun decryptBytes(data: ByteArray, password: String): ByteArray? {
    return try {
        val salt = data.copyOfRange(4, 20); val iv = data.copyOfRange(20, 32); val body = data.copyOfRange(32, data.size)
        val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 120000, 256)
        val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key.encoded, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        cipher.doFinal(body)
    } catch(e: Exception) { null }
}

// Backup content: the JSON the app restores from, plus the workbook a human can read.
fun backupPayload(ctx: Context): ByteArray {
    val bos = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(bos).use { z ->
        z.putNextEntry(java.util.zip.ZipEntry("backup.json")); z.write(backupJson(ctx).toByteArray(Charsets.UTF_8)); z.closeEntry()
        z.putNextEntry(java.util.zip.ZipEntry("PenKhata-data.xlsx")); z.write(exportWorkbook(ctx)); z.closeEntry()
        ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.listFiles()
            ?.filter { it.extension.equals("pdf", true) }
            ?.forEach { f ->
                z.putNextEntry(java.util.zip.ZipEntry("pdf/" + f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
    }
    return bos.toByteArray()
}
fun backupZip(ctx: Context, out: OutputStream) {
    ZipOutputStream(out).use { zos ->
        zos.putNextEntry(ZipEntry("backup.json"))
        zos.write(backupJson(ctx).toByteArray(Charsets.UTF_8))
        zos.closeEntry()
        ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.listFiles()
            ?.filter { it.extension.equals("pdf", true) }
            ?.forEach { f ->
                zos.putNextEntry(ZipEntry("pdf/" + f.name))
                f.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
    }
}

fun restoreZip(ctx: Context, input: InputStream): String {
    var summary = ""
    var pdfs = 0
    val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
    dir?.mkdirs()
    ZipInputStream(BufferedInputStream(input)).use { zis ->
        var entry = zis.nextEntry
        while(entry != null) {
            val name = entry.name
            if(name == "backup.json") {
                summary = restoreJson(ctx, zis.readBytes().toString(Charsets.UTF_8))
            } else if(name.startsWith("pdf/") && dir != null) {
                val target = File(dir, name.removePrefix("pdf/"))
                if(!target.exists()) { FileOutputStream(target).use { zis.copyTo(it) }; pdfs++ }
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
    }
    return if(summary.isEmpty()) "That zip has no backup.json inside" else "$summary PDFs restored: $pdfs."
}

// One bill row from the JSON shape used by the backup and by the importer.
fun insertBillRow(w: android.database.sqlite.SQLiteDatabase, o: JSONObject, ms: Long) {
    val cv = android.content.ContentValues()
    cv.put("ms", ms); cv.put("quote", if(o.optBoolean("quote", false)) 1 else 0)
    cv.put("inv", o.optString("inv")); cv.put("date", o.optString("date"))
    cv.put("payMode", o.optString("payMode")); cv.put("delNote", o.optString("delNote"))
    cv.put("buyer", o.optString("buyer")); cv.put("bgst", o.optString("bgst"))
    cv.put("baddr1", o.optString("baddr1")); cv.put("baddr2", o.optString("baddr2"))
    cv.put("blmk", o.optString("blmk")); cv.put("bpin", o.optString("bpin"))
    cv.put("bphone", o.optString("bphone")); cv.put("bstate", o.optString("bstate"))
    cv.put("total", o.optDouble("total", 0.0)); cv.put("taxable", o.optDouble("taxable", 0.0))
    cv.put("cgst", o.optDouble("cgst", 0.0)); cv.put("sgst", o.optDouble("sgst", 0.0))
    cv.put("igst", o.optDouble("igst", 0.0)); cv.put("tax", o.optDouble("tax", 0.0))
    cv.put("interState", if(o.optBoolean("interState", false)) 1 else 0)
    cv.put("cogs", o.optDouble("cogs", 0.0)); cv.put("profit", o.optDouble("profit", 0.0))
    cv.put("paid", o.optDouble("paid", 0.0)); cv.put("balance", o.optDouble("balance", 0.0))
    cv.put("bd", o.optDouble("bd", 0.0)); cv.put("exch", o.optDouble("exch", 0.0))
    cv.put("cash", o.optDouble("cash", 0.0)); cv.put("upi", o.optDouble("upi", 0.0)); cv.put("card", o.optDouble("card", 0.0))
    cv.put("finance", o.optString("finance")); cv.put("seller", o.optJSONObject("seller")?.toString() ?: "")
    cv.put("lines", o.optJSONArray("lines")?.toString() ?: "[]")
    w.insertWithOnConflict("bills", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
fun restoreJson(ctx: Context, text: String): String {
    // the parse alone is seconds on a 7 MB file, so the bar starts before it
    restoreProgress.value = RestoreProgress("Reading the file", 0, 1, true)
    val root = try { JSONObject(text) } catch(e: Exception) {
        restoreEnd(); return "That file is not a PenKhata backup" }
    if(root.optString("type") != "penkhata-backup") { restoreEnd(); return "That file is not a PenKhata backup" }
    restoreProblems.clear()
    // the file says how many rows it holds, so the bar can be a real fraction rather than a guess
    var rowTotal = 0
    for(t in listOf("invoices", "ledger", "expenses", "stock", "customers")) rowTotal += root.optJSONArray(t)?.length() ?: 0
    for((t, _) in BACKUP_TABLES) rowTotal += root.optJSONArray(t)?.length() ?: 0
    restoreBegin("Preparing", rowTotal)
    val prefs = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val ed = prefs.edit()
    var settingsCount = 0
    root.optJSONObject("settings")?.let { settings ->
        for(k in settings.keys()) {
            if(k == "appPin") continue
            val raw = settings.opt(k)
            // a boolean written back as a string makes every getBoolean() throw later
            when(raw) {
                is Boolean -> ed.putBoolean(k, raw)
                is Number -> ed.putInt(k, raw.toInt())
                else -> ed.putString(k, raw?.toString() ?: "")
            }
            settingsCount++
        }
    }
    ed.apply()
    val w = db(ctx).writableDatabase
    var inv = 0; var led = 0; var exp = 0; var st = 0
    w.beginTransaction()
    try {
        // a restore replaces the book, so the freeze is lifted for its duration and put back after
        try {
            w.execSQL("DROP TRIGGER IF EXISTS trg_bills_frozen_update")
            w.execSQL("DROP TRIGGER IF EXISTS trg_bills_frozen_delete")
        } catch(e: Exception) { noteLoadError("freeze lift", e) }
        // a restore replaces what is there, rather than merging two shops together
        for(t in listOf("bills", "ledger", "expenses", "stock")) w.delete(t, null, null)
        // the newer tables are restored only when the file carries them: an older backup must not
        // wipe what the phone already has
        var extra = 0
        for((table, cols) in BACKUP_TABLES) {
            val arr = root.optJSONArray(table) ?: continue
            restoreStep("Restoring " + table)
            extra += restoreTable(ctx, table, cols, arr)
        }
        // a shop with no outlet cannot number a bill; make one if the file carried none
        try { ensureBranch(ctx) } catch(e: Exception) { }
        // the customer master is replaced only when the file actually carries one: an older
        // backup has no customers, and wiping the list would lose names that never billed
        if((root.optJSONArray("customers")?.length() ?: 0) > 0) w.delete("customers", null, null)
        root.optJSONArray("invoices")?.let { arr ->
            for(i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                insertBillRow(w, o, o.optLong("ms", System.currentTimeMillis() + i)); inv++; restoreTick()
            }
        }
        root.optJSONArray("ledger")?.let { arr ->
            for(i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cv = android.content.ContentValues()
                cv.put("id", o.optLong("id", System.currentTimeMillis() + i)); cv.put("date", o.optString("date"))
                cv.put("party", o.optString("party")); cv.put("type", o.optString("type"))
                cv.put("amt", o.optDouble("amt", 0.0)); cv.put("descr", o.optString("desc"))
                w.insertWithOnConflict("ledger", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE); led++; restoreTick()
            }
        }
        root.optJSONArray("expenses")?.let { arr ->
            for(i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cv = android.content.ContentValues()
                cv.put("id", o.optLong("id", System.currentTimeMillis() + i)); cv.put("ms", o.optLong("ms", System.currentTimeMillis() + i))
                cv.put("note", o.optString("note")); cv.put("amount", o.optDouble("amount", 0.0))
                w.insertWithOnConflict("expenses", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE); exp++; restoreTick()
            }
        }
        root.optJSONArray("stock")?.let { arr ->
            for(i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cv = android.content.ContentValues()
                cv.put("id", o.optLong("id", System.currentTimeMillis() + i)); cv.put("model", o.optString("model"))
                cv.put("imei", o.optString("imei")); cv.put("hsn", o.optString("hsn"))
                cv.put("cost", o.optDouble("cost", 0.0)); cv.put("mrp", o.optDouble("mrp", 0.0))
                cv.put("qty", o.optInt("qty", 0)); cv.put("supplier", o.optString("supplier")); cv.put("addedOn", o.optString("addedOn"))
                cv.put("brand", o.optString("brand")); cv.put("cls", o.optString("cls")); cv.put("variant", o.optString("variant"))
                w.insertWithOnConflict("stock", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE); st++; restoreTick()
            }
        }
        var cust = 0
        root.optJSONArray("customers")?.let { arr ->
            for(i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val phone = o.optString("phone").trim()
                if(phone.length < 6) continue
                val cv = android.content.ContentValues()
                cv.put("phone", phone); cv.put("name", o.optString("name"))
                cv.put("addr1", o.optString("addr1")); cv.put("addr2", o.optString("addr2"))
                cv.put("lmk", o.optString("lmk")); cv.put("pin", o.optString("pin"))
                cv.put("gst", o.optString("gst")); cv.put("state", o.optString("state"))
                cv.put("firstMs", o.optLong("firstMs", 0)); cv.put("lastMs", o.optLong("lastMs", 0))
                cv.put("bills", o.optInt("bills", 0))
                w.insertWithOnConflict("customers", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                cust++; restoreTick()
            }
        }
        w.setTransactionSuccessful()
    } catch(e: Exception) {
        restoreEnd()
        return "Restore failed: " + (e.message ?: "unknown error")
    } finally {
        w.endTransaction()
    }
    // a backup made before the master existed has no customers: the bills still know them
    restorePhase("Rebuilding customers from the bills", (restoreTotalRows * 88) / 100)
    val rebuilt = rebuildCustomersFromBills(ctx)
    // the restored master may still carry "GALAXY A56 5G 12/256" as one name
    prefs.edit().putBoolean("variantSplitDone", false).apply()
    // backups made before 3.6.2 carry no tax columns; rebuild them from the lines
    restorePhase("Checking the totals", (restoreTotalRows * 96) / 100)
    val repaired = try { repairAggregates(ctx) } catch(e: Exception) { 0 }
    restoreEnd()
    return "Restored $settingsCount settings, $inv invoices, $led ledger entries, $exp expenses, $st stock lines." +
           " Customers rebuilt from bills: " + countRows(ctx, "customers") + "." +
           (if(repaired > 0) " Rebuilt tax for $repaired old bill(s)." else "") +
           (if(restoreProblems.isEmpty()) ""
            else " NOT RESTORED - " + restoreProblems.joinToString("; ") + ". Tell the developer.")
}

fun saveInvoiceData(ctx: Context, ms: Long, isQuote: Boolean, invNo: String, dateStr: String, payMode: String, delNote: String,
                    b: BuyerInfo, sel: SellerInfo, billDiscount: Double, exchange: Double, cash: Double, upi: Double, card: Double,
                    finance: String, calc: BillCalc, items: List<InvItem>) {
    val stock = loadStock(ctx)
    var cogs = 0.0
    for(i in items) cogs += stockCostFor(stock, i) * i.qty
    // per-line figures, scaled by the bill discount, so rate-wise summaries add up
    var baseSum = 0.0
    val divisor = discountDivisor(ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE))
    for(i in items) { val g=i.qty*i.rate; val net=netAfterDiscount(g, i.discount, divisor); baseSum += net/(1+i.taxRate.coerceIn(0.0,100.0)/100.0) }
    val keep = if(baseSum > 0.0) calc.taxable / baseSum else 1.0
    val lines = JSONArray()
    for(i in items) {
        val g = i.qty*i.rate; val net = netAfterDiscount(g, i.discount, divisor)
        val tr = i.taxRate.coerceIn(0.0,100.0); val base = net/(1+tr/100.0)
        val o = JSONObject()
        o.put("desc", i.desc); o.put("hsn", i.hsn); o.put("qty", i.qty); o.put("rate", i.rate)
        o.put("serial", i.serial); o.put("unit", i.unit); o.put("discount", i.discount)
        o.put("taxRate", tr); o.put("taxable", base*keep); o.put("tax", (net-base)*keep)
        o.put("brand", i.brand); o.put("cls", i.cls)
        lines.put(o)
    }
    val sj = JSONObject()
    sj.put("name", sel.name); sj.put("addr", sel.addr); sj.put("phone", sel.phone); sj.put("email", sel.email)
    sj.put("landmark", sel.landmark); sj.put("pincode", sel.pincode); sj.put("gst", sel.gst)
    sj.put("bank", sel.bank); sj.put("ifsc", sel.ifsc); sj.put("juris", sel.juris); sj.put("upi", sel.upi); sj.put("state", sel.state)
    val cv = android.content.ContentValues()
    cv.put("ms", ms); cv.put("quote", if(isQuote) 1 else 0); cv.put("inv", invNo); cv.put("date", dateStr)
    cv.put("payMode", payMode); cv.put("delNote", delNote)
    cv.put("buyer", b.name); cv.put("bgst", b.gst); cv.put("baddr1", b.addr1); cv.put("baddr2", b.addr2)
    cv.put("blmk", b.landmark); cv.put("bpin", b.pincode); cv.put("bphone", b.phone); cv.put("bstate", b.state)
    // the place of supply is recorded, not recomputed later from whoever the buyer happens to be
    cv.put("posState", placeOfSupplyOf(b.state, sel.state))
    cv.put("total", calc.grand); cv.put("taxable", calc.taxable); cv.put("cgst", calc.cgst); cv.put("sgst", calc.sgst)
    cv.put("igst", calc.igst); cv.put("tax", calc.totalTax); cv.put("interState", if(calc.interState) 1 else 0)
    cv.put("cogs", cogs); cv.put("profit", calc.taxable - cogs); cv.put("paid", calc.paid); cv.put("balance", calc.balance)
    cv.put("bd", billDiscount); cv.put("exch", exchange); cv.put("cash", cash); cv.put("upi", upi); cv.put("card", card)
    cv.put("finance", finance); cv.put("seller", sj.toString()); cv.put("lines", lines.toString())
    // who did it and from which outlet: the basis of every later dispute
    val pref = ctx.getSharedPreferences("penkhata_data", Context.MODE_PRIVATE)
    val br = loadBranches(ctx).firstOrNull { it.code == activeBranchCode(pref) } ?: loadBranches(ctx).firstOrNull()
    cv.put("branch", br?.code ?: ""); cv.put("series", br?.series ?: "")
    cv.put("salesman", activePerson(pref)); cv.put("deliveryDate", dateStr)
    upsertCustomer(ctx, b, ms)
    db(ctx).writableDatabase.insertWithOnConflict("bills", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
fun saveLedgerEntry(ctx: Context, e: LedgerEntry) {
    val cv = android.content.ContentValues()
    cv.put("id", System.currentTimeMillis()); cv.put("date", e.date); cv.put("party", e.party)
    cv.put("type", e.type); cv.put("amt", e.amount); cv.put("descr", e.desc)
    db(ctx).writableDatabase.insertWithOnConflict("ledger", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}
fun loadLedger(ctx: Context): List<LedgerEntry> {
    val l = mutableListOf<LedgerEntry>()
    try {
        db(ctx).readableDatabase.rawQuery("SELECT id,date,party,type,amt,descr FROM ledger ORDER BY id", null).use { c ->
            while(c.moveToNext()) l.add(LedgerEntry(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "", c.getDouble(4), c.getString(5) ?: ""))
        }
    } catch(e: Exception) { }
    return l
}
fun deleteLedgerEntry(ctx: Context, id: Long) {
    try { db(ctx).writableDatabase.delete("ledger", "id=?", arrayOf(id.toString())) } catch(e: Exception) { }
}
fun numberToWords(num: Long): String {
    if(num==0L) return "Zero"
    val u=arrayOf("","One","Two","Three","Four","Five","Six","Seven","Eight","Nine","Ten","Eleven","Twelve","Thirteen","Fourteen","Fifteen","Sixteen","Seventeen","Eighteen","Nineteen")
    val t=arrayOf("","","Twenty","Thirty","Forty","Fifty","Sixty","Seventy","Eighty","Ninety")
    fun rec(n:Long):String{
        if(n<20) return u[n.toInt()]
        if(n<100) return t[(n/10).toInt()] + " " + u[(n%10).toInt()]
        if(n<1000) return u[(n/100).toInt()] + " Hundred " + rec(n%100)
        if(n<100000) return rec(n/1000) + " Thousand " + rec(n%1000)
        if(n<10000000) return rec(n/100000) + " Lakh " + rec(n%100000)
        return rec(n/10000000) + " Crore " + rec(n%10000000)
    }
    return rec(num).trim().replace(Regex("\\s+"), " ")
}
fun amountInWords(amount: Double): String {
    var rupees = amount.toLong()
    var paise = Math.round((amount - rupees) * 100).toInt()
    if(paise >= 100) { rupees += 1; paise = 0 }
    val rw = if(rupees == 1L) "One Rupee" else "${numberToWords(rupees)} Rupees"
    return if(paise == 0) "$rw Only" else "$rw and ${numberToWords(paise.toLong())} Paise Only"
}
// Draws the amount in words inside the free width: shrinks the text until it fits,
// and only wraps to a second line if even the smallest size is too wide.
fun drawAmountInWords(c: Canvas, text: String, x: Float, baseY: Float, p: Paint, width: Float) {
    val startSize = p.textSize
    var size = startSize
    while(size > 7f && p.measureText(text) > width) { size -= 0.5f; p.textSize = size }
    if(p.measureText(text) <= width) {
        c.drawText(text, x, baseY, p)
    } else {
        var y = baseY
        for(l in wrapLines(text, p, width).take(2)) { c.drawText(l, x, y, p); y += p.textSize + 1f }
    }
    p.textSize = startSize
}
// Breaks text into lines that fit 'width': honours explicit newlines, wraps on spaces,
// and hard-splits a single word longer than the cell. Canvas.drawText never breaks on a
// newline character, so every multi-line value must go through this.
fun wrapLines(text: String, p: Paint, width: Float): List<String> {
    val out = mutableListOf<String>()
    if(text.isBlank()) return out
    for(raw in text.replace("\r\n", "\n").split("\n")) {
        val words = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if(words.isEmpty()) continue
        var line = ""
        for(w0 in words) {
            var word = w0
            while(p.measureText(word) > width && word.length > 1) {
                var cut = word.length
                while(cut > 1 && p.measureText(word.substring(0, cut)) > width) cut--
                if(line.isNotEmpty()) { out.add(line); line = "" }
                out.add(word.substring(0, cut)); word = word.substring(cut)
            }
            line = if(line.isEmpty()) word else "$line $word"
            if(p.measureText(line) > width && line.contains(' ')) {
                out.add(line.substringBeforeLast(' ')); line = line.substringAfterLast(' ')
            }
        }
        if(line.isNotEmpty()) out.add(line)
    }
    return out
}
fun qtyText(q: Double): String = if(q == q.toLong().toDouble()) q.toLong().toString() else q.toString()
fun blockHeight(text: String, p: Paint, width: Float, gap: Float = 2f): Float {
    val n = wrapLines(text, p, width).size
    return if(n == 0) 0f else n * (p.textSize + gap)
}
fun drawBlock(c: Canvas, text: String, x: Float, baseY: Float, p: Paint, width: Float, gap: Float = 2f): Float {
    var y = baseY
    for(l in wrapLines(text, p, width)) { c.drawText(l, x, y, p); y += p.textSize + gap }
    return y
}

fun createPdf(ctx: Context, isQuote: Boolean, invNo: String, date: String, payMode: String, delNote: String,
              sName: String, sAddr: String, sPhone: String, sEmail: String, sLandmark: String, sPincode: String,
              sGst: String, sBank: String, sIfsc: String, sJuris: String,
              bName: String, bAddr1: String, bAddr2: String, bLandmark: String, bPincode: String, bPhone: String,
              bGst: String, bState: String, items: List<InvItem>, calc: BillCalc, finance: String, ms: Long, sUpi: String, outDir: File): File {
    val doc = PdfDocument(); var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
    var c = page.canvas; val p = Paint(); val bp = Paint().apply{style=Paint.Style.STROKE; strokeWidth=1f}
    val m=20f; val w=555f; val h=800f; val midX=m+w/2
    c.drawRect(m, m, m+w, m+h, bp)
    p.isFakeBoldText=true; p.textAlign=Paint.Align.CENTER; p.textSize=14f
    c.drawText(if(isQuote) "QUOTATION" else "TAX INVOICE", midX, m+15, p)
    c.drawLine(m, m+20, m+w, m+20, bp)
    // Seller (top) and buyer (bottom) cells: every value is wrapped inside its own cell and the
    // cell heights are measured from the wrapped text, so nothing crosses a divider or the page edge.
    val r1=m+20; val pad=8f
    val leftX=m+5; val leftW=midX-leftX-8f
    val qX=midX+(m+w-midX)/2; val labX=midX+4f; val labW=qX-labX-4f; val valX=qX+4f; val valW=(m+w)-valX-6f
    val nameP=Paint(p).apply{textSize=12f; isFakeBoldText=true; textAlign=Paint.Align.LEFT}
    val bodyP=Paint(p).apply{textSize=9f; isFakeBoldText=false; textAlign=Paint.Align.LEFT}
    val sDetail=listOf(
        if(sLandmark.isBlank()) "" else "Landmark: $sLandmark",
        if(sPincode.isBlank()) "" else "Pincode: $sPincode",
        if(sPhone.isBlank()) "" else "Ph: $sPhone",
        sEmail
    )
    val sGstLine=if(sGst.isBlank()) "" else "GSTIN: $sGst"
    val bGstLine=if(bGst.isBlank()) "" else "GSTIN: $bGst"
    val bStateLine = if(bState.isBlank()) "" else
        "State: $bState  \u00b7  Place of Supply: " + bState + " - " + stateName(bState)
    val bAddr2Shown = if(bAddr2.trim().equals(bAddr1.trim(), true)) "" else bAddr2
    val bDetail=listOf(bAddr1, bAddr2Shown,
        if(bLandmark.isBlank()) "" else "Landmark: $bLandmark",
        if(bPincode.isBlank()) "" else "Pincode: $bPincode",
        if(bPhone.isBlank()) "" else "Ph: $bPhone")
    fun linesH(lines: List<String>): Float = lines.fold(0f) { acc, t -> acc + blockHeight(t, bodyP, leftW) }
    val sellerH=blockHeight(sName,nameP,leftW)+2f+blockHeight(sAddr,bodyP,leftW)+linesH(sDetail)+blockHeight(sGstLine,bodyP,leftW)+pad
    val buyerH=blockHeight("Buyer: $bName",nameP,leftW)+2f+linesH(bDetail)+blockHeight(bGstLine,bodyP,leftW)+blockHeight(bStateLine,bodyP,leftW)+pad
    val rows=listOf("No" to invNo, "Date" to date, "Del. Note" to delNote, "Pay Mode" to payMode)
    val rowHs=rows.map{ (l,v) -> maxOf(blockHeight(l,bodyP,labW), blockHeight(v,bodyP,valW))+4f }
    val topH=maxOf(sellerH, rowHs[0]+rowHs[1])+pad
    val botH=maxOf(buyerH, rowHs[2]+rowHs[3])+pad
    val midY=r1+topH; val r1End=midY+botH
    c.drawLine(midX,r1,midX,r1End,bp); c.drawLine(m,midY,m+w,midY,bp)
    var ty=r1+pad+nameP.textSize
    ty=drawBlock(c,sName,leftX,ty,nameP,leftW)+2f
    ty=drawBlock(c,sAddr,leftX,ty,bodyP,leftW)
    for(l in sDetail) ty=drawBlock(c,l,leftX,ty,bodyP,leftW)
    drawBlock(c,sGstLine,leftX,ty,bodyP,leftW)
    var buyY=midY+pad+nameP.textSize
    buyY=drawBlock(c,"Buyer: $bName",leftX,buyY,nameP,leftW)+2f
    for(l in bDetail) buyY=drawBlock(c,l,leftX,buyY,bodyP,leftW)
    buyY=drawBlock(c,bGstLine,leftX,buyY,bodyP,leftW)
    drawBlock(c,bStateLine,leftX,buyY,bodyP,leftW)
    val topSplit=r1+topH*(rowHs[0]/(rowHs[0]+rowHs[1])); val botSplit=midY+botH*(rowHs[2]/(rowHs[2]+rowHs[3]))
    c.drawLine(midX,topSplit,m+w,topSplit,bp); c.drawLine(midX,botSplit,m+w,botSplit,bp); c.drawLine(qX,r1,qX,r1End,bp)
    fun rightRow(l:String, v:String, top:Float) { val base=top+4f+bodyP.textSize; drawBlock(c,l,labX,base,bodyP,labW); drawBlock(c,v,valX,base,bodyP,valW) }
    rightRow(rows[0].first,rows[0].second,r1); rightRow(rows[1].first,rows[1].second,topSplit)
    rightRow(rows[2].first,rows[2].second,midY); rightRow(rows[3].first,rows[3].second,botSplit)
    p.textSize=10f; p.textAlign=Paint.Align.LEFT; p.isFakeBoldText=false

    val tTop=r1End; val hH=20f
    val c1=m;val w1=30f;val c2=c1+w1;val w2=200f;val c3=c2+w2;val w3=50f;val c4=c3+w3;val w4=60f;val c5=c4+w4;val w5=70f;val c6=c5+w5;val w6=50f;val c7=c6+w6;val w7=95f
    fun vLine(top:Float,bot:Float){c.drawLine(c2,top,c2,bot,bp);c.drawLine(c3,top,c3,bot,bp);c.drawLine(c4,top,c4,bot,bp);c.drawLine(c5,top,c5,bot,bp);c.drawLine(c6,top,c6,bot,bp);c.drawLine(c7,top,c7,bot,bp)}
    val descW=w2-10f
    val detailPaint=Paint(p).apply{ textSize=8f; textAlign=Paint.Align.LEFT }
    fun rowLines(it: InvItem): Pair<List<String>, List<String>> {
        val descLines = wrapLines(it.desc, p, descW).take(3)
        val discNote = if(it.discount>0.004) "Disc ${fmt(it.discount)}%  -${fmt(discountAmount(it.qty*it.rate, it.discount, calc.discountDivisor))}" else ""
        val detailLines = listOf(if(it.serial.isNotEmpty()) "SR/IMEI: ${it.serial}" else "", discNote)
            .filter{it.isNotBlank()}.flatMap{ wrapLines(it, detailPaint, descW).take(1) }
        return descLines to detailLines
    }
    fun rowHeight(it: InvItem): Float {
        val (d, det) = rowLines(it)
        return Math.max(20f, 6f + d.size*12f + det.size*10f)
    }
    val rowHeights = items.map { rowHeight(it) }
    val totalsRowH = 18f; val totalsBottom = 700f
    var totalsRowCount = 2
    if(calc.itemDiscount + calc.billDiscount > 0.004) totalsRowCount++
    totalsRowCount += if(calc.interState) 1 else 2
    if(Math.abs(calc.roundOff) >= 0.005) totalsRowCount++
    val limitLast = totalsBottom - (totalsRowCount*totalsRowH + 26f) - 6f
    val limitMid = m + h - 40f
    // work out how the rows fall across pages before drawing anything
    val pages = mutableListOf<MutableList<Int>>()
    var idx = 0
    var firstPage = true
    while(idx < items.size) {
        val top = if(firstPage) tTop+hH else m+50f+hH
        var rest = 0f
        for(k in idx until items.size) rest += rowHeights[k]
        val limit = if(top + rest <= limitLast) limitLast else limitMid
        val pg = mutableListOf<Int>()
        var used = 0f
        while(idx < items.size && (pg.isEmpty() || top + used + rowHeights[idx] <= limit)) {
            pg.add(idx); used += rowHeights[idx]; idx++
        }
        pages.add(pg); firstPage = false
    }
    if(pages.isEmpty()) pages.add(mutableListOf())
    // The greedy fill can leave the last page taller than the space above the totals block.
    // Move the overflowing tail down to a fresh page until every page fits.
    while(pages.isNotEmpty()) {
        val li = pages.size - 1
        val topL = if(li == 0) tTop+hH else m+50f+hH
        var used = 0f
        val keep = mutableListOf<Int>(); val move = mutableListOf<Int>()
        for(k in pages[li]) {
            if(topL + used + rowHeights[k] <= limitLast) { keep.add(k); used += rowHeights[k] } else move.add(k)
        }
        if(move.isEmpty()) break
        if(keep.isEmpty()) {
            keep.add(move.removeAt(0))
            if(move.isEmpty()) { pages[li] = keep; break }
        }
        pages[li] = keep
        pages.add(move)
    }
    val totalPages = pages.size
    var pageNo = 1
    var y = tTop+hH
    var tableTop = tTop
    for(pgIdx in pages.indices) {
        if(pgIdx > 0) {
            c.drawLine(m,y,m+w,y,bp)
            p.textSize=8f; p.isFakeBoldText=false; p.textAlign=Paint.Align.RIGHT
            c.drawText("Page $pageNo of $totalPages", m+w-5, m+h+15, p)
            doc.finishPage(page)
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
            c = page.canvas
            c.drawRect(m, m, m+w, m+h, bp)
            p.isFakeBoldText=true; p.textAlign=Paint.Align.CENTER; p.textSize=14f
            c.drawText(if(isQuote) "QUOTATION" else "TAX INVOICE", midX, m+15, p)
            c.drawLine(m, m+20, m+w, m+20, bp)
            p.isFakeBoldText=false; p.textSize=9f; p.textAlign=Paint.Align.LEFT
            c.drawText("Continued  \u00b7  No: $invNo  \u00b7  $date", m+5, m+36, p)
            tableTop = m+50f
        }
        c.drawLine(m,tableTop,m+w,tableTop,bp); c.drawLine(m,tableTop+hH,m+w,tableTop+hH,bp)
        vLine(tableTop,tableTop+hH)
        p.isFakeBoldText=true; p.textAlign=Paint.Align.CENTER; p.textSize=10f
        c.drawText("SI",c1+w1/2,tableTop+14,p); c.drawText("Desc",c2+w2/2,tableTop+14,p); c.drawText("HSN",c3+w3/2,tableTop+14,p)
        c.drawText("Qty",c4+w4/2,tableTop+14,p); c.drawText("Rate Incl.",c5+w5/2,tableTop+14,p); c.drawText("Per",c6+w6/2,tableTop+14,p); c.drawText("Amt",c7+w7/2,tableTop+14,p)
        p.isFakeBoldText=false
        y = tableTop+hH
        for(i in pages[pgIdx]) {
            val it = items[i]
            val (descLines, detailLines) = rowLines(it)
            c.drawText("${i+1}",c1+w1/2,y+14,p); p.textAlign=Paint.Align.LEFT
            var lineY=y+14f
            for(l in descLines) { c.drawText(l,c2+5,lineY,p); lineY+=12f }
            for(l in detailLines) { c.drawText(l,c2+5,lineY+1f,detailPaint); lineY+=10f }
            p.textAlign=Paint.Align.CENTER; c.drawText(it.hsn,c3+w3/2,y+14,p); c.drawText(qtyText(it.qty),c4+w4/2,y+14,p)
            c.drawText(fmt(it.rate),c5+w5/2,y+14,p); c.drawText(it.unit,c6+w6/2,y+14,p)
            p.textAlign=Paint.Align.RIGHT; c.drawText(fmt(it.rate*it.qty),m+w-5,y+14,p)
            y += rowHeights[i]
        }
    }
    c.drawLine(m,y,m+w,y,bp)
    p.textSize=8f; p.isFakeBoldText=false; p.textAlign=Paint.Align.RIGHT
    c.drawText("Page $pageNo of $totalPages", m+w-5, m+h+15, p)
    // Totals block grows upward from a fixed bottom line, so the extra rows a GST bill
    // needs (discount, IGST, round-off, payment) can never push into the declaration area.
    val tX=c7; val rowH=totalsRowH
    val totalRows=mutableListOf<Pair<String,String>>()
    totalRows.add("Gross Value" to fmt(calc.gross))
    val totalDiscount=calc.itemDiscount+calc.billDiscount
    if(totalDiscount>0.004) totalRows.add("Less Discount" to "-"+fmt(totalDiscount))
    if(calc.marginBuyback > 0.004) totalRows.add("Less buyback (not taxable)" to fmt(calc.marginBuyback))
    totalRows.add("Taxable Value" to fmt(calc.taxable))
    if(calc.interState) totalRows.add("IGST" to fmt(calc.igst))
    else { totalRows.add("CGST" to fmt(calc.cgst)); totalRows.add("SGST" to fmt(calc.sgst)) }
    if(Math.abs(calc.roundOff)>=0.005) totalRows.add("Round Off" to (if(calc.roundOff>0) "+" else "")+fmt(calc.roundOff))
    val totalsH=totalRows.size*rowH+26f
    val fTop=totalsBottom-totalsH
    c.drawLine(m,fTop,m+w,fTop,bp)
    p.textAlign=Paint.Align.RIGHT; p.textSize=10f; p.isFakeBoldText=false
    var ry=fTop
    for((l,v) in totalRows) {
        c.drawText(l,tX-10,ry+13,p); c.drawText(v,m+w-5,ry+13,p)
        c.drawLine(tX,ry,tX,ry+rowH,bp); c.drawLine(tX,ry+rowH,m+w,ry+rowH,bp); ry+=rowH
    }
    p.isFakeBoldText=true
    c.drawText("Grand Total",tX-10,ry+17,p); c.drawText("\u20b9 "+fmt(calc.grand),m+w-5,ry+17,p)
    val dy=700f
    c.drawLine(tX,fTop,tX,dy,bp)
    p.isFakeBoldText=false; p.textAlign=Paint.Align.LEFT
    val leftLimit=tX-10-(m+5)-4f
    var ly=fTop+16f
    drawAmountInWords(c, "Amount: "+amountInWords(calc.grand), m+5, ly, p, leftLimit)
    p.textSize=9f
    val finParts = finance.split("|")
    val isFinBill = finParts.size >= 6 && finParts[0] == "FINANCE"
    if(calc.paid>0.004) {
        val parts=mutableListOf<String>()
        if(calc.cash>0.004) parts.add("Cash "+fmt(calc.cash))
        if(calc.upi>0.004) parts.add("UPI "+fmt(calc.upi))
        if(calc.card>0.004) parts.add("Card "+fmt(calc.card))
        ly+=14f
        val head = if(isFinBill) "Down payment: \u20b9 " else "Paid: \u20b9 "
        drawAmountInWords(c, head+fmt(calc.paid)+(if(parts.isEmpty()) "" else " ("+parts.joinToString(", ")+")"), m+5, ly, p, leftLimit)
    }
    if(Math.abs(calc.balance)>0.004) { ly+=13f; c.drawText("Balance Due: \u20b9 "+fmt(calc.balance),m+5,ly,p) }
    if(calc.exchange>0.004) { ly+=13f; c.drawText("Exchange adjusted: \u20b9 "+fmt(calc.exchange),m+5,ly,p) }
    if(calc.marginBuyback>0.004) { ly+=13f; c.drawText("Less buyback (not taxable): \u20b9 "+fmt(calc.marginBuyback),m+5,ly,p) }
    // the date after which this bill can only be corrected by a credit note
    try {
        val dl = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date(creditNoteDeadline(ms)))
        ly+=13f; c.drawText("Correction deadline: " + dl, m+5, ly, p)
    } catch(e: Exception) { }
    // the finance strip: who lent, how much, how long, and what he pays each month
    if(isFinBill) {
        val lender = finParts[1]; val months = finParts[2]; val emi = finParts[3].toDoubleOrNull() ?: 0.0
        val disb = finParts[4]; val loanId = finParts[5]
        ly+=14f; p.isFakeBoldText=true
        drawAmountInWords(c, "Finance: "+lender, m+5, ly, p, leftLimit); p.isFakeBoldText=false
        ly+=12f
        drawAmountInWords(c, "Disbursement \u20b9 "+disb+"  \u00b7  "+months+" months  \u00b7  EMI \u20b9 "+fmt(emi)+" x "+months+" = \u20b9 "+fmt(emi*(months.toIntOrNull() ?: 0)), m+5, ly, p, leftLimit)
        if(loanId.isNotBlank()) { ly+=12f; c.drawText("Loan / App ID: "+loanId, m+5, ly, p) }
    } else if(finance.isNotBlank()) { ly+=13f; drawAmountInWords(c, "Finance: "+finance, m+5, ly, p, leftLimit) }
    p.textSize=10f
    if(sBank.isNotEmpty()) {
        val bankY=Math.min(ly+30f, dy-16f)
        if(bankY>ly+12f) {
            c.drawText("Bank Details:",m+5,bankY-9f,p); p.isFakeBoldText=true
            drawAmountInWords(c, "$sBank | $sIfsc", m+5, bankY, p, leftLimit); p.isFakeBoldText=false
        }
    }
    c.drawLine(m,dy,tX,dy,bp); p.isFakeBoldText=false; p.textSize=8f
    c.drawText("Declaration: We declare this invoice shows the actual price of goods.",m+5,dy+12,p)
    c.drawText("Subject to $sJuris Jurisdiction",m+5,dy+22,p); p.isFakeBoldText=true
    c.drawText("Goods are covered by the manufacturer's warranty. DOA units are replaced as per brand policy.",m+5,dy+35,p)
    c.drawLine(c5,dy,m+w,dy,bp)
    p.textSize=10f; p.isFakeBoldText=true; p.textAlign=Paint.Align.CENTER
    val sigX = (c5 + m + w) / 2
    c.drawText("For, $sName",sigX,dy+20,p)
    c.drawText("Authorised Signatory",sigX,m+h-10,p)
    // No payment QR on the invoice. It carried a live amount, so a bill paid in full still invited
    // a second payment, and the amount could disagree with the stored total. The invoice states
    // what was paid; collecting money is the counter's job, not the paper's.
    p.isFakeBoldText=false; p.textSize=8f; p.textAlign=Paint.Align.CENTER
    c.drawText("Computer generated invoice.",midX,m+h+15,p)
    doc.finishPage(page)
    val safeNo = invNo.replace(Regex("[^A-Za-z0-9._-]"), "-").ifBlank { if(isQuote) "Quote" else "Inv" }
    if(!outDir.exists()) outDir.mkdirs()
    val f = File(outDir, "${safeNo}_${ms}.pdf")
    doc.writeTo(FileOutputStream(f)); doc.close()
    return f
}
// Runs on the main thread; kept out of createPdf so drawing and writing can happen on IO.
// Is the Play Services code scanner usable on this phone?
fun playScannerAvailable(ctx: Context): Boolean =
    GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS

// Fallback: photograph the barcode with the system camera and decode it with the
// bundled ML Kit model, which needs no Play Services at all.
fun makeScanPhotoFile(ctx: Context): File {
    val dir = File(ctx.cacheDir, "scan").apply { mkdirs() }
    return File(dir, "scan_${System.currentTimeMillis()}.jpg")
}
fun decodeBarcodeFromImage(ctx: Context, f: File, onResult: (String) -> Unit) {
    try {
        val image = InputImage.fromFilePath(ctx, android.net.Uri.fromFile(f))
        BarcodeScanning.getClient().process(image)
            .addOnSuccessListener { barcodes ->
                val v = barcodes.firstOrNull()?.rawValue
                if(v.isNullOrBlank()) Toast.makeText(ctx, "No barcode found in the photo", Toast.LENGTH_LONG).show()
                else onResult(v)
            }
            .addOnFailureListener { e -> Toast.makeText(ctx, "Could not read the photo: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show() }
    } catch(e: Exception) {
        Toast.makeText(ctx, "Could not read the photo: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show()
    }
}
fun cameraScanIntent(ctx: Context, target: File): Intent? {
    return try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", target)
        Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } catch(e: Exception) {
        Toast.makeText(ctx, "Camera scan unavailable: " + (e.message ?: "unknown"), Toast.LENGTH_LONG).show()
        null
    }
}
fun openPdf(ctx: Context, f: File) {
    // getting a shareable uri can fail on its own (provider path not configured, file gone);
    // saying "no PDF viewer" for that sent us chasing the wrong problem once already
    val uri = try {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", f)
    } catch(e: Exception) {
        Toast.makeText(ctx, "Could not prepare the PDF: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        return
    }
    try {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "View"))
    } catch(e: ActivityNotFoundException) {
        Toast.makeText(ctx, "No PDF viewer is installed on this phone", Toast.LENGTH_LONG).show()
    } catch(e: Exception) {
        Toast.makeText(ctx, "Could not open the PDF: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
    }
}
