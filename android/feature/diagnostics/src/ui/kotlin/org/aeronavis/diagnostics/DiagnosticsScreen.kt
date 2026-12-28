package org.aeronavis.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun DiagnosticsScreen(
    state: DiagnosticsUiState,
    onRetryStationarySetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = state.statusHeadline, style = MaterialTheme.typography.titleMedium)
                Text(text = state.statusDetail, style = MaterialTheme.typography.bodyMedium)
                if (state.retryAllowed) {
                    Button(onClick = onRetryStationarySetup) {
                        Text("Retry stationary check")
                    }
                }
            }
        }

        if (state.showParkedDiagnostics) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(text = "Parked Sensor Diagnostics", style = MaterialTheme.typography.titleSmall)
                    DiagnosticRow("Gyroscope", state.gyroStatusText)
                    DiagnosticRow("IMU rate", state.imuRateText)
                    DiagnosticRow("Last fix age", state.lastFixAgeText)
                    DiagnosticRow("Satellites used", state.usedSatellitesText)
                    DiagnosticRow("NavIC observed", state.navicCountText)
                    DiagnosticRow("Data gaps", state.dataGapsText)
                    DiagnosticRow("Thermal status", state.thermalText)
                    DiagnosticRow("Guidance mode", state.eligibleGuidanceText)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
