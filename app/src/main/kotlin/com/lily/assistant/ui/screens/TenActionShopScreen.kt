package com.lily.assistant.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.MediaFileHelper
import com.lily.assistant.data.MetaConnectManager
import com.lily.assistant.data.TenActionProduct
import com.lily.assistant.data.TenActionSaleRecord
import kotlinx.coroutines.launch
import java.io.File

private val WhiteCardBg = Color(0xFFFFFFFF)
private val SoftCanvasBg = Color(0xFFF4F6FA)
private val InkDark = Color(0xFF0F172A)
private val InkMuted = Color(0xFF475569)
private val CardBorder = Color(0xFFE2E8F0)
private val BrandGreen = Color(0xFF16A34A)
private val BrandBlue = Color(0xFF0284C7)

@Composable
fun TenActionShopScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var products by remember { mutableStateOf(store.getTenActionProducts()) }
    var salesLedger by remember { mutableStateOf(store.getTenActionSales()) }
    var activeSection by remember { mutableIntStateOf(0) } // 0 = Shop Items, 1 = Daily Sales Object Ledger
    var showAddDialog by remember { mutableStateOf(false) }
    var photoTargetProductId by remember { mutableStateOf<String?>(null) }
    var whatsappShareProduct by remember { mutableStateOf<TenActionProduct?>(null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val pid = photoTargetProductId
        if (uri != null && pid != null) {
            val saved = MediaFileHelper.copyUriToExternalImage(ctx, uri, "ten_action_images", "prod")
            if (saved != null) {
                val updated = products.map {
                    if (it.id == pid) it.copy(imagePath = saved.absolutePath) else it
                }
                products = updated
                store.saveTenActionProducts(updated)
            }
        }
        photoTargetProductId = null
    }

    val today = remember { store.todayDateFormatted() }
    val todaySoldTotal = remember(salesLedger, today) {
        salesLedger.filter { it.date == today }.sumOf { it.quantity }
    }
    val totalStockRemaining = remember(products) {
        products.sumOf { it.stock }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(SoftCanvasBg)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // White Shop Header
        Surface(
            color = WhiteCardBg,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.2.dp, CardBorder),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.ShoppingCart, contentDescription = "Ten Action Shop", tint = BrandBlue)
                        Column {
                            Text("Ten Action", color = InkDark, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                            Text("অনলাইন শপ ডেমো • সাদা থিম", color = InkMuted, fontSize = 12.sp)
                        }
                    }
                    Button(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("ten_action_add_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Product", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("পণ্য যোগ", fontSize = 12.sp)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShopStatPill("আজকের তারিখ", today, Modifier.weight(1f))
                    ShopStatPill("আজকের সেল", "$todaySoldTotal পিস", Modifier.weight(1f))
                    ShopStatPill("মোট স্টক", "$totalStockRemaining পিস", Modifier.weight(1f))
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeSection == 0,
                        onClick = { activeSection = 0 },
                        leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("প্রোডাক্ট ও স্টক (${products.size})") },
                        modifier = Modifier.weight(1f).testTag("ten_action_tab_products")
                    )
                    FilterChip(
                        selected = activeSection == 1,
                        onClick = { activeSection = 1 },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("দৈনিক সেল অবজেক্ট (${salesLedger.size})") },
                        modifier = Modifier.weight(1f).testTag("ten_action_tab_sales")
                    )
                }
            }
        }

        if (activeSection == 0) {
            products.forEach { prod ->
                TenActionProductWhiteCard(
                    product = prod,
                    today = today,
                    onPickPhoto = {
                        photoTargetProductId = prod.id
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onSellMinusOne = {
                        if (prod.stock <= 0) {
                            Toast.makeText(ctx, "${prod.name}-এর স্টক শেষ!", Toast.LENGTH_SHORT).show()
                        } else {
                            val (newProducts, newSales) = store.recordTenActionSale(prod.id, 1)
                            products = newProducts
                            salesLedger = newSales
                            Toast.makeText(ctx, "✅ ১টি সেল হয়েছে (স্টক থেকে -১ বিয়োগ ও আজকের সেলে যোগ)", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onRestockOne = {
                        val updated = products.map {
                            if (it.id == prod.id) it.copy(stock = it.stock + 1) else it
                        }
                        products = updated
                        store.saveTenActionProducts(updated)
                    },
                    onShareWhatsApp = { whatsappShareProduct = prod }
                )
            }
        } else {
            // Separate Daily Sales Object Ledger grouped by Date
            Surface(
                color = WhiteCardBg,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "দৈনিক সেলের আলাদা অবজেক্ট ও হিসাব",
                        color = InkDark,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        "প্রোডাক্ট কার্ডের '-' (সেল) বাটনে চাপ দিলে স্টক থেকে কমে সরাসরি এই আলাদা সেল অবজেক্টে তারিখ ও সময়সহ জমা হয়।",
                        color = InkMuted,
                        fontSize = 12.sp
                    )
                    if (salesLedger.isEmpty()) {
                        Text("এখনো কোনো সেল রেকর্ড হয়নি। প্রোডাক্ট কার্ডে '-' বাটনে চাপ দিন।", color = InkMuted, fontSize = 13.sp)
                    } else {
                        val grouped = salesLedger.groupBy { it.date }
                        grouped.forEach { (date, records) ->
                            val daySum = records.sumOf { it.quantity }
                            Surface(
                                color = SoftCanvasBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("📅 তারিখ: $date", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("মোট সেল: $daySum পিস", color = BrandGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                    records.forEach { rec ->
                                        Text(
                                            "• ${rec.time} — ${rec.productName} (${rec.color}): -${rec.quantity} পিস | অবশিষ্ট স্টক: ${rec.remainingStock}",
                                            color = InkDark,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddTenActionProductDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, price, stock ->
                val newProd = TenActionProduct(
                    id = "ta_${System.currentTimeMillis()}",
                    name = name,
                    imagePath = "",
                    color = "সাদা (White)",
                    price = price,
                    stock = stock,
                    soldToday = 0,
                    lastSaleDate = today
                )
                val updated = listOf(newProd) + products
                products = updated
                store.saveTenActionProducts(updated)
                showAddDialog = false
            }
        )
    }

    whatsappShareProduct?.let { prod ->
        WhatsAppProductSendDialog(
            store = store,
            product = prod,
            onDismiss = { whatsappShareProduct = null },
            onSendViaApp = { phoneInput ->
                shareProductToWhatsAppApp(ctx, prod, phoneInput)
                whatsappShareProduct = null
            },
            onSendViaMetaCloud = { phoneInput ->
                scope.launch {
                    val caption = buildProductMessage(prod)
                    val token = store.whatsappAccessToken.ifBlank { store.metaApiKey }
                    val res = MetaConnectManager.sendWhatsAppMessage(
                        phoneNumberId = store.whatsappPhoneNumberId,
                        accessToken = token,
                        toPhone = phoneInput,
                        messageText = caption
                    )
                    Toast.makeText(ctx, "${res.title}: ${res.detail}", Toast.LENGTH_LONG).show()
                }
                whatsappShareProduct = null
            }
        )
    }
}

@Composable
private fun ShopStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = SoftCanvasBg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, CardBorder),
        modifier = modifier
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = InkMuted, fontSize = 10.5.sp)
            Text(value, color = InkDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TenActionProductWhiteCard(
    product: TenActionProduct,
    today: String,
    onPickPhoto: () -> Unit,
    onSellMinusOne: () -> Unit,
    onRestockOne: () -> Unit,
    onShareWhatsApp: () -> Unit
) {
    val bitmap = remember(product.imagePath) {
        if (product.imagePath.isNotBlank() && File(product.imagePath).exists()) {
            BitmapFactory.decodeFile(product.imagePath)
        } else null
    }

    Surface(
        color = WhiteCardBg,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.2.dp, CardBorder),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1. প্রথমে নাম (Name First)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(product.name, color = InkDark, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (product.price > 0) {
                    Text("৳${product.price}", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }

            // 2. তারপরে ছবি (Photo Second)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SoftCanvasBg)
                    .clickable(onClick = onPickPhoto),
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = product.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Add, contentDescription = "Add Photo", tint = BrandBlue, modifier = Modifier.size(36.dp))
                        Text("ছবি যুক্ত করতে ট্যাপ করুন", color = InkMuted, fontSize = 12.sp)
                    }
                }
            }

            // 3. তারপরে কালার: সাদা (White Color Third)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("কালার:", color = InkMuted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Surface(
                    color = Color.White,
                    shape = CircleShape,
                    border = BorderStroke(1.5.dp, Color(0xFF94A3B8)),
                    modifier = Modifier.size(18.dp)
                ) {}
                Text(product.color, color = InkDark, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }

            // 4. তারপরে দৈনিক সেল (- মাইনাস বাটন + তারিখ) এবং 5. লাস্টে স্টক
            Surface(
                color = SoftCanvasBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("সেল ($today): ${product.soldToday} পিস", color = BrandGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("লাস্ট স্টক: ${product.stock} পিস", color = InkDark, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = onSellMinusOne,
                            modifier = Modifier.testTag("ten_action_minus_${product.id}"),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(0xFFFEE2E2),
                                contentColor = Color(0xFFB91C1C)
                            )
                        ) {
                            Text("- সেল (-১)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        IconButton(
                            onClick = onRestockOne,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add Stock", tint = BrandBlue)
                        }
                    }
                }
            }

            // Direct WhatsApp photo + details sender
            Button(
                onClick = onShareWhatsApp,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("ten_action_wa_${product.id}"),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send WhatsApp")
                Spacer(Modifier.width(6.dp))
                Text("WhatsApp-এ ছবি ও দাম পাঠান", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun AddTenActionProductDialog(
    onDismiss: () -> Unit,
    onAdd: (String, Int, Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var stock by remember { mutableStateOf("10") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WhiteCardBg,
        titleContentColor = InkDark,
        textContentColor = InkDark,
        title = { Text("Ten Action — নতুন পণ্য যোগ", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("পণ্যের নাম") }, singleLine = true)
                Text("কালার: সাদা (White)", color = InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it.filter { ch -> ch.isDigit() } },
                    label = { Text("দাম (টাকা)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = stock,
                    onValueChange = { stock = it.filter { ch -> ch.isDigit() } },
                    label = { Text("প্রাথমিক স্টক সংখ্যা") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onAdd(name.trim(), price.toIntOrNull() ?: 0, stock.toIntOrNull() ?: 0)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White)
            ) { Text("যোগ করুন") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("বাতিল", color = InkMuted) }
        }
    )
}

@Composable
private fun WhatsAppProductSendDialog(
    store: AppConfigStore,
    product: TenActionProduct,
    onDismiss: () -> Unit,
    onSendViaApp: (String) -> Unit,
    onSendViaMetaCloud: (String) -> Unit
) {
    val savedContacts = remember { store.getContacts() }
    var phone by remember { mutableStateOf(savedContacts.firstOrNull()?.phone.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WhiteCardBg,
        titleContentColor = InkDark,
        textContentColor = InkDark,
        title = { Text("WhatsApp-এ ছবি পাঠান", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("পণ্য: ${product.name} • কালার: ${product.color} • স্টক: ${product.stock}", fontSize = 12.sp, color = InkMuted)
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("গ্রাহকের WhatsApp নম্বর (যেমন 88017...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (savedContacts.isNotEmpty()) {
                    Text("সেভ করা কন্টাক্ট:", fontSize = 11.5.sp, color = InkMuted)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        savedContacts.take(6).forEach { c ->
                            AssistChip(
                                onClick = { phone = c.phone },
                                label = { Text("${c.name} (${c.phone})", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSendViaApp(phone) },
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White)
            ) { Text("WhatsApp অ্যাপে পাঠান") }
        },
        dismissButton = {
            if (store.whatsappConnected) {
                TextButton(onClick = { onSendViaMetaCloud(phone) }) {
                    Text("Cloud API", color = BrandBlue)
                }
            }
            TextButton(onClick = onDismiss) { Text("বন্ধ", color = InkMuted) }
        }
    )
}

private fun buildProductMessage(prod: TenActionProduct): String {
    return buildString {
        append("Ten Action Online Shop\n")
        append("পণ্য: ${prod.name}\n")
        append("কালার: ${prod.color}\n")
        if (prod.price > 0) append("দাম: ৳${prod.price}\n")
        append("স্টক আছে: ${prod.stock} পিস")
    }
}

private fun shareProductToWhatsAppApp(
    context: android.content.Context,
    prod: TenActionProduct,
    rawPhone: String
) {
    val msg = buildProductMessage(prod)
    val digits = rawPhone.filter { it.isDigit() }
    val imageFile = prod.imagePath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }

    val intent = Intent(Intent.ACTION_SEND).apply {
        if (imageFile != null) {
            type = "image/*"
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", imageFile)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            type = "text/plain"
        }
        putExtra(Intent.EXTRA_TEXT, msg)
        if (digits.length >= 10) {
            val normalized = if (digits.startsWith("01")) "88$digits" else digits
            putExtra("jid", "$normalized@s.whatsapp.net")
        }
        setPackage("com.whatsapp")
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        if (digits.length >= 10 && imageFile == null) {
            val normalized = if (digits.startsWith("01")) "88$digits" else digits
            val waUrl = "https://wa.me/$normalized?text=${Uri.encode(msg)}"
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waUrl))) }
        } else {
            context.startActivity(Intent.createChooser(Intent(intent).setPackage(null), "WhatsApp-এ শেয়ার করুন"))
        }
    }
}
