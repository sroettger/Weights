package com.tsuro.weights

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.ui.screens.launchBrowserOrCustomTab
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.WeightsTheme

/**
 * Displays Weights' Health Connect permission usage & privacy rationale when opened from
 * Android System Settings -> Health Connect -> Weights -> Privacy policy.
 */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WeightsTheme(themeMode = "dark") {
                val c = LocalDeckColors.current
                val context = LocalContext.current
                Surface(modifier = Modifier.fillMaxSize(), color = c.bg) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 540.dp)
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = "Weights · Health Connect Privacy & Data Usage",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = c.text,
                            )
                            Text(
                                text = "Weights processes Health Connect data strictly locally on your device to calibrate daily training readiness and log completed workouts. Zero health metrics are sent to any developer server or third-party tracker.",
                                fontSize = 13.sp,
                                color = c.textSecondary,
                            )

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, c.borderStrong),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("READ PERMISSIONS (ON-DEVICE READINESS)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.accent)
                                    Text("• Heart Rate, Resting Heart Rate & HRV (RMSSD): Computes your 28-day baseline vs. today's recovery (including calm overnight HR for Garmin Connect) to adjust working sets and Karvonen HR zones.", fontSize = 12.sp, color = c.textSecondary)
                                    Text("• Sleep Sessions: Factors overnight sleep duration & efficiency into daily readiness.", fontSize = 12.sp, color = c.textSecondary)
                                    Text("• Exercise & Steps: Detects recent bouldering/climbing and cardio volume over the last 72h to protect finger tendons and avoid leg/pull fatigue overlap.", fontSize = 12.sp, color = c.textSecondary)
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, c.borderStrong),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("WRITE PERMISSIONS (WORKOUT LOGGING)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.teal)
                                    Text("• Exercise, Heart Rate & Active Calories: Saves completed gym strength, Zone 2 / VO₂max cardio, and Beastmaker finger sessions back to Health Connect.", fontSize = 12.sp, color = c.textSecondary)
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { launchBrowserOrCustomTab(context, "https://sroettger.github.io/Weights/privacy/") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Full Privacy Policy")
                                }
                                Button(
                                    onClick = { finish() },
                                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Done", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
