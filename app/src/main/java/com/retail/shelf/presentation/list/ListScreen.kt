package com.retail.shelf.presentation.list

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.retail.shelf.domain.manager.*
import com.retail.shelf.data.ai.GeminiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

@ExperimentalPermissionsApi
@Composable
fun ListScreen(navController: NavController) {
    val context = LocalContext.current
    val targetManager = TargetManager
    // Local copy of items for UI state, synced with manager
    val items = remember { mutableStateListOf<TargetManager.TargetItem>() }
    var budget by remember { mutableStateOf("") }
    
    val settingsManager = SettingsManager
    var showSettingsDialog by remember { mutableStateOf(false) }

    // Colors - TERMINATOR PALETTE
    val TerminatorRed = Color(0xFFFF0000) // Pure Red
    val TerminatorDarkRed = Color(0xFF8B0000)
    val TerminatorBlack = Color(0xFF000000)
    val TerminatorWhite = Color(0xFFE0E0E0)
    val TerminatorGrid = Color(0xFF330000)

    // Fonts
    val TerminatorFont = FontFamily.Monospace

    // Load initial data
    LaunchedEffect(Unit) {
        targetManager.loadInitialTargets(settingsManager.isHumorEnabled)
        items.clear()
        items.addAll(targetManager.targets)
        budget = targetManager.totalBudget.toString()
    }

    // Calculate totals
    val totalSum = items.sumOf { (it.estimatedPrice * it.quantity).toDouble() }
    val budgetVal = budget.toDoubleOrNull() ?: 0.0
    val isOverBudget = budgetVal > 0 && totalSum > budgetVal
    val overBudgetAmount = if (isOverBudget) totalSum - budgetVal else 0.0

    // AI Assistant Section
    var showAssistantDialog by remember { mutableStateOf(false) }
    var chatInput by remember { mutableStateOf("") }
    var isAiLoading by remember { mutableStateOf(false) }
    val geminiManager = remember { com.retail.shelf.data.ai.GeminiManager() } 
    val coroutineScope = rememberCoroutineScope()
    
    var chatHistory by remember { mutableStateOf(listOf<GeminiManager.ChatMessage>()) }
    val listState = rememberLazyListState()

    LaunchedEffect(chatHistory.size) {
        if (chatHistory.isNotEmpty()) {
            listState.animateScrollToItem(chatHistory.size - 1)
        }
    }

    Box(modifier = Modifier
        .fillMaxSize()
        .background(TerminatorBlack) // BLACK BACKGROUND
    ) {
        // Optional Grid Overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 50.dp.toPx()
            val width = size.width
            val height = size.height
            for (x in 0..width.toInt() step step.toInt()) {
                drawLine(
                    color = TerminatorGrid,
                    start = Offset(x.toFloat(), 0f),
                    end = Offset(x.toFloat(), height),
                    strokeWidth = 1f
                )
            }
            for (y in 0..height.toInt() step step.toInt()) {
                drawLine(
                    color = TerminatorGrid,
                    start = Offset(0f, y.toFloat()),
                    end = Offset(width, y.toFloat()),
                    strokeWidth = 1f
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            // Header
            Box(modifier = Modifier.fillMaxWidth().border(1.dp, TerminatorRed).padding(8.dp)) {
                Text(
                    text = "ЦЕЛИ МИССИИ", // Changed from "СПИСОК ЦЕЛЕЙ"
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = TerminatorRed,
                    fontFamily = TerminatorFont,
                    modifier = Modifier.align(Alignment.Center)
                )

                IconButton(
                    onClick = { showSettingsDialog = true },
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TerminatorRed)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Manual Add Input
            var newItemName by remember { mutableStateOf("") }
            
            val voiceInputManager = remember { VoiceInputManager(context) }
            val isListening by voiceInputManager.isListening.collectAsState()
            val recognitionResult by voiceInputManager.recognitionState.collectAsState()

            LaunchedEffect(Unit) { voiceInputManager.init() }
            DisposableEffect(Unit) { onDispose { voiceInputManager.destroy() } }

            LaunchedEffect(recognitionResult) {
                val currentResult = recognitionResult
                if (currentResult != null && !currentResult.startsWith("ERROR")) {
                    newItemName = currentResult
                    voiceInputManager.clearState()
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .border(1.dp, TerminatorRed)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = newItemName,
                    onValueChange = { newItemName = it },
                    textStyle = TextStyle(
                        color = TerminatorRed,
                        fontFamily = TerminatorFont,
                        fontSize = 18.sp
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .background(Color.Transparent)
                        .padding(start = 8.dp),
                    singleLine = true,
                    decorationBox = { innerTextField ->
                        if (newItemName.isEmpty()) {
                            Text("ВВЕДИТЕ ЦЕЛЬ...", color = TerminatorRed.copy(alpha = 0.5f), fontFamily = TerminatorFont)
                        }
                        innerTextField()
                    }
                )
                
                IconButton(onClick = { voiceInputManager.startListening() }) {
                    Icon(
                        Icons.Default.Mic, 
                        contentDescription = "Voice", 
                        tint = if (isListening) Color.White else TerminatorRed
                    )
                }
                
                IconButton(onClick = {
                    if (newItemName.isNotBlank()) {
                        val newItem = TargetManager.TargetItem(newItemName, 1f, 0f)
                        targetManager.addTarget(newItem)
                        items.add(newItem)
                        newItemName = ""
                    }
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Add", tint = TerminatorRed)
                }
            }

            // Table Header
            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp, top = 8.dp)) {
                Text("ОБЪЕКТ", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontFamily = TerminatorFont, color = TerminatorRed)
                Text("СТОИМ.", modifier = Modifier.width(70.dp), fontWeight = FontWeight.Bold, fontFamily = TerminatorFont, color = TerminatorRed)
            }
            Divider(color = TerminatorRed, thickness = 2.dp)

            // List
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(items.size) { index ->
                    val item = items[index]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp), // More spacing
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${index + 1}.${item.name.uppercase()}", modifier = Modifier.weight(1f), fontFamily = TerminatorFont, color = TerminatorWhite)
                        Text("${item.estimatedPrice.toInt()}", modifier = Modifier.width(60.dp), fontFamily = TerminatorFont, color = TerminatorWhite)

                        IconButton(
                            onClick = {
                                targetManager.removeTarget(item)
                                items.remove(item)
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Complete", tint = TerminatorRed)
                        }
                    }
                    Divider(color = TerminatorRed.copy(alpha = 0.3f), thickness = 1.dp)
                }
            }

            // Footer
            Spacer(modifier = Modifier.height(8.dp))
            Divider(color = TerminatorRed, thickness = 3.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("ИТОГО: ${totalSum.toInt()}", fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = TerminatorFont, color = TerminatorRed)
            }

            // Buttons
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { navController.navigate("scan") },
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color.Transparent),
                    border = androidx.compose.foundation.BorderStroke(2.dp, TerminatorRed),
                    modifier = Modifier.weight(1f).height(50.dp)
                ) {
                    Text("СКАНЕР", color = TerminatorRed, fontFamily = TerminatorFont, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        showAssistantDialog = true
                        chatHistory = emptyList()
                    },
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color.Transparent),
                    border = androidx.compose.foundation.BorderStroke(2.dp, TerminatorRed),
                    modifier = Modifier.weight(1f).height(50.dp)
                ) {
                    Text("NET", color = TerminatorRed, fontFamily = TerminatorFont, fontSize = 18.sp, fontWeight = FontWeight.Bold) // "NETWORK/Assistant"
                }
            }
        }

        // Assistant Dialog
        if (showAssistantDialog) {
            AlertDialog(
                onDismissRequest = { showAssistantDialog = false },
                backgroundColor = TerminatorBlack,
                contentColor = TerminatorRed,
                title = { Text("SKYNET INTERFACE", color = TerminatorRed, fontWeight = FontWeight.Bold, fontFamily = TerminatorFont) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .weight(1f, fill=false)
                                .heightIn(max=300.dp)
                                .fillMaxWidth()
                                .background(Color.Black)
                                .border(1.dp, TerminatorRed)
                                .padding(8.dp)
                        ) {
                            if (chatHistory.isEmpty()) {
                                item { Text("ОЖИДАНИЕ ВВОДА...", color = TerminatorRed.copy(alpha=0.5f), fontFamily = TerminatorFont) }
                            }
                            items(chatHistory) { msg ->
                                val isUser = msg.role == "user"
                                Text(
                                    text = "${if (isUser) "USER" else "SKYNET"}: ${msg.content.uppercase()}",
                                    color = if (isUser) TerminatorWhite else TerminatorRed,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    fontFamily = TerminatorFont
                                )
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextField(
                                value = chatInput,
                                onValueChange = { chatInput = it.uppercase() },
                                placeholder = { Text("КОМАНДА...", color = TerminatorRed.copy(alpha=0.5f), fontFamily = TerminatorFont) },
                                modifier = Modifier.weight(1f),
                                colors = TextFieldDefaults.textFieldColors(
                                    textColor = TerminatorRed,
                                    backgroundColor = Color.Black,
                                    cursorColor = TerminatorRed,
                                    focusedIndicatorColor = TerminatorRed,
                                    unfocusedIndicatorColor = TerminatorRed.copy(alpha=0.5f)
                                ),
                                textStyle = TextStyle(fontFamily = TerminatorFont)
                            )
                            Button(
                                onClick = {
                                    if (chatInput.isNotBlank()) {
                                        val userMsg = chatInput
                                        chatInput = ""
                                        isAiLoading = true
                                        val newHistory = chatHistory + GeminiManager.ChatMessage("user", userMsg)
                                        chatHistory = newHistory
                                        
                                        coroutineScope.launch {
                                            val result = geminiManager.sendChat(newHistory)
                                            result.onSuccess { response ->
                                                 // Simple parsing for list update (mocked for brevity)
                                                 val jsonRegex = "```json([\\s\\S]*?)```".toRegex()
                                                 val match = jsonRegex.find(response)
                                                 var displayText = response
                                                 
                                                 if (match != null) {
                                                    displayText = response.replace(jsonRegex, "").trim()
                                                    try {
                                                        val jsonStr = match.groupValues[1]
                                                        val arr = JSONArray(jsonStr)
                                                        for(i in 0 until arr.length()) {
                                                            val obj = arr.getJSONObject(i)
                                                            val name = obj.getString("name")
                                                            val q = obj.optDouble("quantity", 1.0).toFloat()
                                                            items.add(TargetManager.TargetItem(name, q))
                                                            TargetManager.addTarget(TargetManager.TargetItem(name, q))
                                                        }
                                                    } catch(e: Exception) {}
                                                 }
                                                 chatHistory = chatHistory + GeminiManager.ChatMessage("assistant", displayText)
                                            }
                                            isAiLoading = false
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(backgroundColor = TerminatorRed)
                            ) { Text(">", color = Color.Black, fontWeight = FontWeight.Bold) }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    Button(
                        onClick = { showAssistantDialog = false },
                        colors = ButtonDefaults.buttonColors(backgroundColor = Color.Transparent),
                        border = androidx.compose.foundation.BorderStroke(1.dp, TerminatorRed)
                    ) { Text("TERMINATE", color = TerminatorRed, fontFamily = TerminatorFont) }
                }
            )
        }
        
        // Settings Dialog (Generic)
        if (showSettingsDialog) {
             AlertDialog(
                onDismissRequest = { showSettingsDialog = false },
                backgroundColor = TerminatorBlack,
                title = { Text("SYSTEM CONFIG", color = TerminatorRed, fontFamily = TerminatorFont) },
                text = {
                     Column {
                         Row(verticalAlignment = Alignment.CenterVertically) {
                             Text("HUMOR MODE", Modifier.weight(1f), color = TerminatorRed, fontFamily = TerminatorFont)
                             Switch(
                                 checked = settingsManager.isHumorEnabled, 
                                 onCheckedChange = { 
                                     settingsManager.isHumorEnabled = it 
                                     targetManager.loadInitialTargets(it)
                                     items.clear(); items.addAll(targetManager.targets)
                                 },
                                 colors = SwitchDefaults.colors(checkedThumbColor = TerminatorRed, checkedTrackColor = TerminatorDarkRed)
                             )
                         }
                         Row(verticalAlignment = Alignment.CenterVertically) {
                             Text("VOICE UPLINK", Modifier.weight(1f), color = TerminatorRed, fontFamily = TerminatorFont)
                             Switch(
                                 checked = settingsManager.isVoiceInputEnabled, 
                                 onCheckedChange = { settingsManager.isVoiceInputEnabled = it },
                                 colors = SwitchDefaults.colors(checkedThumbColor = TerminatorRed, checkedTrackColor = TerminatorDarkRed)
                             )
                         }
                     }
                },
                confirmButton = { 
                    Button(
                        onClick = { showSettingsDialog = false },
                        colors = ButtonDefaults.buttonColors(backgroundColor = TerminatorRed)
                    ) { Text("CONFIRM", color = Color.Black, fontFamily = TerminatorFont, fontWeight = FontWeight.Bold) } 
                }
             )
        }
    }
}
