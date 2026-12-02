package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors

@Composable
fun AuthScreen(
    hasExistingAccount: Boolean,
    authError: String?,
    onAuthenticate: (operatorName: String, passcode: String) -> Unit
) {
    var operatorName by remember { mutableStateOf("Desk Operator") }
    var passcode by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(TerminalColors.ObsidianBg, TerminalColors.CharcoalSurface)
                )
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_art_1796253014362),
                contentDescription = "ApexQuant Emblem",
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, TerminalColors.GoldAccent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.app_name).uppercase(),
                style = MaterialTheme.typography.displaySmall,
                color = TerminalColors.TextPrimary
            )
            Text(
                text = stringResource(R.string.terminal_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.GoldAccent
            )
            Spacer(Modifier.height(20.dp))

            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = TerminalColors.BullEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (hasExistingAccount) "UNLOCK QUANT DESK" else "INITIALIZE OPERATOR DESK",
                        style = MaterialTheme.typography.titleMedium,
                        color = TerminalColors.TextPrimary
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.auth_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = TerminalColors.TextSecondary
                )
                Spacer(Modifier.height(14.dp))

                if (!hasExistingAccount) {
                    OutlinedTextField(
                        value = operatorName,
                        onValueChange = { operatorName = it },
                        label = { Text("Operator Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("operator_name_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TerminalColors.GoldAccent,
                            unfocusedBorderColor = TerminalColors.TerminalBorder
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                }

                OutlinedTextField(
                    value = passcode,
                    onValueChange = { passcode = it },
                    label = { Text(if (hasExistingAccount) "Enter Operator Passcode" else "Create Passcode (min 4 chars)") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("passcode_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TerminalColors.GoldAccent,
                        unfocusedBorderColor = TerminalColors.TerminalBorder
                    )
                )

                if (!authError.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = authError,
                        style = MaterialTheme.typography.bodySmall,
                        color = TerminalColors.BearCrimson
                    )
                }

                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { onAuthenticate(operatorName, passcode) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("auth_submit_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TerminalColors.BullEmerald,
                        contentColor = TerminalColors.ObsidianBg
                    )
                ) {
                    Text(
                        text = if (hasExistingAccount) "UNLOCK WORKSTATION" else "CREATE DESK & CONNECT FEEDS",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Live WebSocket Feeds: Coinbase Exchange WS (zero key). Optional Equities/Broker APIs configurable in Secrets.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TerminalColors.TextMuted
                )
            }
        }
    }
}
