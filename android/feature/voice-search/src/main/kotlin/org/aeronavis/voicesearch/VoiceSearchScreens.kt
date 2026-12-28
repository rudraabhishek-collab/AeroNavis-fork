package org.aeronavis.voicesearch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun VoiceSearchScreen(
    state: VoiceSearchUiState,
    onMicClick: () -> Unit,
    onStopRecording: () -> Unit,
    onTranscriptChanged: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onOpenLanguageSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Voice Destination Search", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = onOpenLanguageSettings) {
                Text(state.selectedLanguage.displayName)
            }
        }

        state.statusMessage?.let { msg ->
            Text(text = msg, style = MaterialTheme.typography.bodyMedium)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.recordingState == RecordingState.RECORDING) {
                Button(onClick = onStopRecording) {
                    Text("Stop Recording")
                }
            } else {
                Button(
                    onClick = onMicClick,
                    enabled = state.recordingState != RecordingState.TRANSCRIBING
                ) {
                    Text(
                        if (state.recordingState == RecordingState.TRANSCRIBING) {
                            "Transcribing..."
                        } else {
                            "Speak Destination"
                        }
                    )
                }
            }
        }

        OutlinedTextField(
            value = state.editableTranscript,
            onValueChange = onTranscriptChanged,
            label = { Text("Destination transcript") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Button(
            onClick = onSubmitSearch,
            enabled = state.editableTranscript.trim().length >= 2
        ) {
            Text("Search Destination")
        }
    }
}

@Composable
fun LanguageSettingsScreen(
    selectedLanguage: VoiceLanguageOption,
    onSelectLanguage: (VoiceLanguageOption) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Voice & Guidance Language", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Choose one of the 11 supported Indian languages. Saved locally on this device.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(8.dp)) {
                VoiceLanguageOption.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(text = option.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(text = option.code, style = MaterialTheme.typography.bodySmall)
                        }
                        RadioButton(
                            selected = option == selectedLanguage,
                            onClick = { onSelectLanguage(option) }
                        )
                    }
                }
            }
        }

        OutlinedButton(onClick = onBack) {
            Text("Back")
        }
    }
}
