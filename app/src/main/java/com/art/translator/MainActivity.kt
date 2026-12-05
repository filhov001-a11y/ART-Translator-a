package com.art.translator

// Redesign visual 0.2.0 — ART-Translator-a
// O que mudou SÓ no visual (a lógica de OCR + tradução do ML Kit continua igual):
// - Tema escuro refinado: fundo #0E0E16, superfícies #1C1B2A, violeta #C4B5FD
// - Cabeçalho com logo, passos 1-2-3 e cartões com cantos de 20dp
// - Idioma em chips grandes, com rolagem horizontal, em vez de 4 botões apertados
// - Área de upload maior, prévia da imagem com 320dp, ContentScale.Crop e botões Trocar/Remover
// - Status virou cartão com barra de progresso; botão principal com 56dp de altura
// - Cartões de resultado com botão Copiar e botão "Nova imagem" no fim
// - A 4ª tela das imagens (tradução DENTRO do balão) ainda é um conceito futuro:
//   a v0.1.0 não apaga o texto original nem redesenha os balões.
// Para aplicar: substitua app/src/main/java/com/art/translator/MainActivity.kt
// por este arquivo e gere o APK pelo GitHub Actions (Android Debug APK).

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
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

private val Background = Color(0xFF0E0E16)
private val SurfaceColor = Color(0xFF1C1B2A)
private val CardColor = Color(0xFF211F30)
private val Primary = Color(0xFFC4B5FD)
private val PrimaryDark = Color(0xFF8E70D8)
private val OnPrimary = Color(0xFF1A1033)
private val Muted = Color(0xFFB8B4C8)
private val Faint = Color(0xFF8F8A9F)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ArtTranslatorApp() }
    }
}

@Composable
private fun ArtTranslatorApp() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var language by remember { mutableStateOf(SourceLanguage.JAPANESE) }
    var originalText by remember { mutableStateOf("") }
    var translatedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Escolha uma imagem de mangá para começar.") }
    var busy by remember { mutableStateOf(false) }

    fun resetAll() {
        selectedUri = null
        previewBitmap = null
        originalText = ""
        translatedText = ""
        status = "Escolha uma imagem de mangá para começar."
    }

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
                status = if (previewBitmap != null) "Imagem carregada. Toque em Extrair e traduzir."
                else "Não foi possível abrir esta imagem."
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Primary,
            secondary = PrimaryDark,
            background = Background,
            surface = SurfaceColor,
            onPrimary = OnPrimary
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Background) {
            Column(
                modifier = Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Cabeçalho
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MenuBook, contentDescription = null, tint = OnPrimary, modifier = Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text("ART Translator", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("Traduza mangás para português", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("0.1.0", color = Primary, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(SurfaceColor).padding(horizontal = 10.dp, vertical = 6.dp))
                }

                // Passos 1-2-3
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepChip("1", "Escolher", active = selectedUri == null)
                    StepChip("2", "Idioma", active = selectedUri != null && originalText.isBlank())
                    StepChip("3", "Traduzir", active = translatedText.isNotBlank())
                }

                // Idioma
                OutlinedCard(
                    colors = CardDefaults.outlinedCardColors(containerColor = SurfaceColor),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("IDIOMA ORIGINAL", color = Primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SourceLanguage.entries.forEach { option ->
                                FilterChip(
                                    selected = language == option,
                                    onClick = { language = option },
                                    label = { Text(option.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Primary,
                                        selectedLabelColor = OnPrimary
                                    )
                                )
                            }
                        }
                        Text("${language.label}  →  Português", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }

                // Escolher imagem / prévia
                if (previewBitmap == null) {
                    OutlinedCard(
                        onClick = { picker.launch("image/*") },
                        colors = CardDefaults.outlinedCardColors(containerColor = SurfaceColor),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = Primary, modifier = Modifier.size(44.dp))
                            Text("Escolher imagem da galeria", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("PNG, JPG, WEBP • toque para escolher", color = Faint, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    previewBitmap?.let { bitmap ->
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))) {
                            Image(
                                bitmap.asImageBitmap(), contentDescription = "Imagem selecionada",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(320.dp)
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Spacer(Modifier.weight(1f))
                                IconButton(
                                    onClick = { picker.launch("image/*") },
                                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.6f))
                                ) { Icon(Icons.Default.Refresh, contentDescription = "Trocar imagem", tint = Color.White) }
                                IconButton(
                                    onClick = { resetAll() },
                                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.6f))
                                ) { Icon(Icons.Default.Close, contentDescription = "Remover imagem", tint = Color.White) }
                            }
                        }
                    }
                }

                // Botão principal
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
                                    } finally { recognizer.close() }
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
                                        } finally { translator.close() }
                                    }
                                } catch (e: Exception) {
                                    status = "Erro: ${e.localizedMessage ?: "não foi possível processar a imagem"}"
                                } finally { busy = false }
                            }
                        }
                    },
                    enabled = !busy && selectedUri != null,
                    colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary, disabledContainerColor = SurfaceColor),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = OnPrimary)
                    else Icon(Icons.Default.Translate, contentDescription = null)
                    Text(if (busy) "  Processando..." else "  Extrair e traduzir", fontWeight = FontWeight.Bold)
                }

                // Status com progresso
                Card(colors = CardDefaults.cardColors(containerColor = SurfaceColor), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (status == "Tradução concluída.") Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Primary)
                            Text(status, color = Color(0xFFC7BDE5), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                        }
                        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
                    }
                }

                if (originalText.isNotBlank()) ResultCard("TEXTO ORIGINAL", originalText, highlighted = false) {
                    clipboard.setText(AnnotatedString(originalText))
                    status = "Texto original copiado."
                }
                if (translatedText.isNotBlank()) ResultCard("TRADUÇÃO EM PORTUGUÊS", translatedText, highlighted = true) {
                    clipboard.setText(AnnotatedString(translatedText))
                    status = "Tradução copiada."
                }

                if (translatedText.isNotBlank()) {
                    OutlinedButton(
                        onClick = { resetAll() },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("Nova imagem") }
                }

                Text(
                    "A tradução aparece abaixo da imagem. Esta versão ainda não substitui o texto dentro dos balões.",
                    color = Faint, style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun StepChip(number: String, label: String, active: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(20.dp))
            .background(if (active) Primary else SurfaceColor)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(number, fontWeight = FontWeight.Bold, color = if (active) OnPrimary else Primary)
        Text(" $label", color = if (active) OnPrimary else Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ResultCard(title: String, text: String, highlighted: Boolean, onCopy: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (highlighted) Color(0xFF3B2A7A) else CardColor
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Primary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copiar", tint = Color.White)
                }
            }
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
