package com.obito.autodraw

import android.os.Bundle
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

private val MatrixGreen = Color(0xFF00E676)
private val DarkBackground = Color(0xFF080D0B)
private val CardBackground = Color(0xFF121B16)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = android.graphics.Color.rgb(8, 13, 11)
        window.navigationBarColor = android.graphics.Color.rgb(8, 13, 11)

        setContent {
            AutoDrawApp()
        }
    }
}

@Composable
fun AutoDrawApp() {
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    var selectedMode by remember { mutableStateOf("Outline") }
    var isDrawing by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        selectedImage = uri
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = MatrixGreen,
            background = DarkBackground,
            surface = CardBackground
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DarkBackground)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(25.dp))

            Text(
                text = "AUTO DRAW",
                color = MatrixGreen,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                text = "VERSION 2.0  //  MATRIX ENGINE",
                color = Color.Gray,
                fontSize = 11.sp
            )

            Spacer(modifier = Modifier.height(35.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = CardBackground
                )
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "IMAGE SOURCE",
                        color = MatrixGreen,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(15.dp))

                    Text(
                        text = if (selectedImage == null)
                            "No image selected"
                        else "Image selected successfully",
                        color = Color.White
                    )

                    Spacer(modifier = Modifier.height(15.dp))

                    Button(
                        onClick = { imagePicker.launch("image/*") }
                    ) {
                        Text("SELECT PHOTO")
                    }
                }
            }

            Spacer(modifier = Modifier.height(25.dp))

            Text(
                "DRAWING MODE",
                color = MatrixGreen,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            listOf("Outline", "Color", "Shading").forEach { mode ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = MatrixGreen
                        )
                    )
                    Text(mode, color = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(25.dp))

            Button(
                onClick = {
                    if (selectedImage != null) isDrawing = true
                },
                enabled = selectedImage != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("START DRAWING")
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = { isDrawing = false },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("STOP DRAWING")
            }

            Spacer(modifier = Modifier.height(15.dp))

            Text(
                text = if (isDrawing)
                    "STATUS: READY FOR DRAWING ENGINE"
                else "STATUS: IDLE",
                color = MatrixGreen,
                fontSize = 12.sp
            )
        }
    }
}
