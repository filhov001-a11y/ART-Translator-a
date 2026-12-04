package com.art.translator

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private enum class SourceLanguage(val label: String, val mlKitCode: String) {
    JAPANESE("Japonês", TranslateLanguage.JAPANESE),
    KOREAN("Coreano", TranslateLanguage.KOREAN),
    CHINESE("Chinês", TranslateLanguage.CHINESE),
    ENGLISH("Inglês", TranslateLanguage.ENGLISH)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ArtTranslatorApp() }
    }
}

@Composable
private fun ArtTranslatorApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var language by remember {
        mutableStateOf(
            when (context.getSharedPreferences(ScreenCaptureService.PREFERENCES_NAME, android.content.Context.MODE_PRIVATE)
                .getString(ScreenCaptureService.PREFERENCE_LANGUAGE, "ja")) {
                "ko" -> SourceLanguage.KOREAN
                "zh" -> SourceLanguage.CHINESE
                "en" -> SourceLanguage.ENGLISH
                else -> SourceLanguage.JAPANESE
            }
        )
    }
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            if (!Settings.canDrawOverlays(context)) {
                android.widget.Toast.makeText(
                    context,
                    "A permissão de sobreposição é necessária para mostrar a tradução sobre o mangá. Ative-a e tente novamente.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                return@rememberLauncherForActivityResult
            }
            context.getSharedPreferences(ScreenCaptureService.PREFERENCES_NAME, android.content.Context.MODE_PRIVATE)
                .edit().putString(ScreenCaptureService.PREFERENCE_LANGUAGE, when (language) {
                    SourceLanguage.KOREAN -> "ko"
                    SourceLanguage.CHINESE -> "zh"
                    SourceLanguage.ENGLISH -> "en"
                    else -> "ja"
                }).apply()
            val captureIntent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
                putExtra(ScreenCaptureService.EXTRA_LANGUAGE, when (language) {
                    SourceLanguage.KOREAN -> ScreenCaptureService.LANG_KOREAN
                    SourceLanguage.CHINESE -> ScreenCaptureService.LANG_CHINESE
                    SourceLanguage.ENGLISH -> ScreenCaptureService.LANG_ENGLISH
                    else -> ScreenCaptureService.LANG_JAPANESE
                })
            }
            if (Settings.canDrawOverlays(context)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(Intent(context, FloatingTranslatorService::class.java))
                } else {
                    context.startService(Intent(context, FloatingTranslatorService::class.java))
                }
            } else {
                android.widget.Toast.makeText(
                    context,
                    "Ative 'Sobrepor a outros apps' para visualizar as traduções na tela.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(captureIntent)
            else context.startService(captureIntent)
        } else {
            android.widget.Toast.makeText(context, "A captura de tela não foi autorizada.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var originalText by remember { mutableStateOf("") }
    var translatedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Escolha uma imagem de mangá para começar.") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedUri = uri
        originalText = ""
        translatedText = ""
        if (uri != null) {
            scope.launch {
                previewBitmap = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)
                            ?.use { BitmapFactory.decodeStream(it) }
                    }
                } catch (_: Exception) { null }
                status = if (previewBitmap != null) "Imagem carregada. Toque em Extrair e traduzir." else
                    "Não foi possível abrir esta imagem."
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFB69CFF),
        secondary = Color(0xFF8E70D8),
        background = Color(0xFF101018),
        surface = Color(0xFF1B1A27)
    ), shapes = Shapes(
        small = RoundedCornerShape(18.dp),
        medium = RoundedCornerShape(24.dp),
        large = RoundedCornerShape(30.dp)
    )) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0D0B16)) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(30.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF211A36))
                ) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("ART TRANSLATOR", style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFBBA8FF), fontWeight = FontWeight.Bold)
                        Text("Leia sem barreiras.", style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, color = Color(0xFFF5F0FF))
                        Text("Traduza mangás e textos na tela para português.",
                            color = Color(0xFFC8C0D8), style = MaterialTheme.typography.bodyMedium)
                        Text("Japonês  •  Coreano  •  Chinês  •  Inglês",
                            color = Color(0xFF9F8BCF), style = MaterialTheme.typography.labelMedium)
                    }
                }

                OutlinedCard(
                    shape = RoundedCornerShape(26.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF39304F)),
                    colors = CardDefaults.outlinedCardColors(containerColor = Color(0xFF191624))
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("TRADUÇÃO SOBRE OUTROS APPS", color = Color(0xFFBBA8FF), fontWeight = FontWeight.Bold)
                        Text("Ative para abrir o menu do ART Translator sobre o leitor de mangás.",
                            color = Color(0xFFB8B4C8), style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            if (Settings.canDrawOverlays(context)) {
                                context.startForegroundService(Intent(context, FloatingTranslatorService::class.java))
                                status = "Botão flutuante ativado. Abra seu leitor e toque em 文A."
                            } else {
                                val permissionIntent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(permissionIntent)
                                status = "Autorize 'Sobrepor a outros apps' e volte para ativar o botão."
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Ativar botão flutuante")
                        }
                        OutlinedButton(onClick = {
                            context.stopService(Intent(context, FloatingTranslatorService::class.java))
                            status = "Botão flutuante desligado."
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Desativar botão flutuante")
                        }
                        OutlinedButton(onClick = {
                            if (!Settings.canDrawOverlays(context)) {
                                val permissionIntent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(permissionIntent)
                                status = "Ative a permissão de sobreposição e depois toque novamente em Autorizar captura."
                            } else {
                                val manager = context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
                                captureLauncher.launch(manager.createScreenCaptureIntent())
                                status = "Confirme na janela do Android para permitir a captura da tela."
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Autorizar captura da tela")
                        }
                        OutlinedButton(onClick = {
                            context.stopService(Intent(context, ScreenCaptureService::class.java))
                            status = "Captura da tela encerrada."
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Parar captura")
                        }
                    }
                }

                OutlinedCard(colors = CardDefaults.outlinedCardColors(containerColor = Color(0xFF1B1A27))) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("IDIOMA DO CONTEÚDO", color = Color(0xFFBBA8FF), fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SourceLanguage.entries.forEach { option ->
                                if (language == option) {
                                    Button(onClick = { language = option }, modifier = Modifier.weight(1f)) {
                                        Text(option.label)
                                    }
                                } else {
                                    OutlinedButton(onClick = { language = option }, modifier = Modifier.weight(1f)) {
                                        Text(option.label)
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.Icon(Icons.Default.Image, contentDescription = null)
                    Text("  Escolher imagem da galeria")
                }

                previewBitmap?.let { bitmap ->
                    Image(bitmap.asImageBitmap(), contentDescription = "Imagem selecionada",
                        modifier = Modifier.fillMaxWidth().height(260.dp))
                }

                Button(
                    onClick = {
                        val uri = selectedUri
                        if (uri == null) {
                            status = "Primeiro escolha uma imagem."
                        } else {
                            scope.launch {
                                busy = true
                                originalText = ""
                                translatedText = ""
                                try {
                                    val image = InputImage.fromFilePath(context, uri)
                                    val recognizer = createRecognizer(language)
                                    val extracted = try {
                                        recognizer.process(image).await().text
                                    } finally {
                                        recognizer.close()
                                    }
                                    if (extracted.isBlank()) {
                                        status = "Nenhum texto foi encontrado. Tente outra imagem."
                                    } else {
                                        originalText = extracted
                                        status = "Baixando o modelo de tradução, se necessário..."
                                        val translator = Translation.getClient(
                                            TranslatorOptions.Builder()
                                                .setSourceLanguage(language.mlKitCode)
                                                .setTargetLanguage(TranslateLanguage.PORTUGUESE)
                                                .build()
                                        )
                                        try {
                                            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                                            translatedText = translator.translate(extracted).await()
                                            status = "Tradução concluída."
                                        } finally {
                                            translator.close()
                                        }
                                    }
                                } catch (e: Exception) {
                                    status = "Erro: ${e.localizedMessage ?: "não foi possível processar a imagem"}"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else androidx.compose.material3.Icon(Icons.Default.Translate, contentDescription = null)
                    Text(if (busy) "  Processando..." else "  Extrair e traduzir")
                }

                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF211A36))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFFBBA8FF)
                        )
                        Text(status, color = Color(0xFFE2D9FA), style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (originalText.isNotBlank()) ResultCard("TEXTO ORIGINAL", originalText)
                if (translatedText.isNotBlank()) ResultCard("TRADUÇÃO EM PORTUGUÊS", translatedText)

                Spacer(Modifier.height(10.dp))
                Text("Na galeria, a tradução aparece abaixo da imagem. No modo flutuante, o texto reconhecido é coberto por uma camada traduzida sobre a tela.",
                    color = Color(0xFF8F8A9F), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ResultCard(title: String, text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211F30))) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Color(0xFFB69CFF), fontWeight = FontWeight.Bold)
            Text(text, color = Color(0xFFF1EFF8), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private fun createRecognizer(language: SourceLanguage): TextRecognizer = when (language) {
    SourceLanguage.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    SourceLanguage.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    SourceLanguage.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    SourceLanguage.ENGLISH -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
}

