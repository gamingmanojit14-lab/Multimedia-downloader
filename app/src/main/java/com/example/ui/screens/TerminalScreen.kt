package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.core.runtime.TerminalLine
import com.example.ui.components.StatusPill
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldHealthy
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TerminalPrompt
import com.example.ui.theme.TerminalSurface
import com.example.ui.theme.TerminalText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    lines: List<TerminalLine>,
    currentPath: String,
    onExecuteCommand: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var commandText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    Scaffold(
        containerColor = TerminalBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TerminalSurface,
                    titleContentColor = TerminalText
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TerminalText
                        )
                    }
                },
                title = {
                    Column {
                        Text("Sandboxed Terminal", style = MaterialTheme.typography.titleMedium, color = TerminalText)
                        Text(currentPath, style = MonoTextStyles.badge, color = TerminalPrompt)
                    }
                },
                actions = {
                    StatusPill(
                        text = "ISOLATED",
                        bg = EmeraldHealthy.copy(alpha = 0.16f),
                        fg = EmeraldHealthy,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(lines) { line ->
                        val color = when {
                            line.isError -> CoralError
                            line.isCommand -> TerminalPrompt
                            else -> TerminalText
                        }
                        Text(
                            text = line.text,
                            style = MonoTextStyles.terminal,
                            color = color
                        )
                    }
                }

                // Quick-command pill bar
                val quickCommands = listOf("health", "engines", "abi", "df", "ls", "env", "help", "clear")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TerminalSurface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickCommands.forEach { cmd ->
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable { onExecuteCommand(cmd) },
                            shape = CircleShape,
                            color = TerminalBackground,
                            border = BorderStroke(1.dp, TerminalPrompt.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = cmd,
                                style = MonoTextStyles.badge,
                                color = TerminalPrompt,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                // Command input bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TerminalSurface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminal_command_input"),
                        placeholder = {
                            Text("Enter runtime command…", style = MonoTextStyles.terminal, color = TerminalText.copy(alpha = 0.5f))
                        },
                        textStyle = MonoTextStyles.terminal.copy(color = TerminalText),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (commandText.isNotBlank()) {
                                onExecuteCommand(commandText)
                                commandText = ""
                            }
                        }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TerminalPrompt,
                            unfocusedBorderColor = TerminalText.copy(alpha = 0.2f),
                            focusedContainerColor = TerminalBackground,
                            unfocusedContainerColor = TerminalBackground
                        )
                    )
                    IconButton(
                        onClick = {
                            if (commandText.isNotBlank()) {
                                onExecuteCommand(commandText)
                                commandText = ""
                            }
                        },
                        modifier = Modifier.testTag("terminal_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Run command",
                            tint = TerminalPrompt,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}
