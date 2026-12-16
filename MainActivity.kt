package com.example.pulsestudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AudioBridge.nativeStart()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0E0E12)
                ) {
                    PulseStudioApp()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        AudioBridge.nativeStop()
    }
}

data class MusicalScale(val name: String, val rootMidi: Int, val intervals: List<Int>)

val availableScales = listOf(
    MusicalScale("F MIN", 5, listOf(0, 2, 3, 5, 7, 8, 10)),
    MusicalScale("C MIN", 0, listOf(0, 2, 3, 5, 7, 8, 10)),
    MusicalScale("A MIN", 9, listOf(0, 2, 3, 5, 7, 8, 10)),
    MusicalScale("D DOR", 2, listOf(0, 2, 3, 5, 7, 9, 10)),
    MusicalScale("G MAJ", 7, listOf(0, 2, 4, 5, 7, 9, 11))
)

val noteNames = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun buildNotesForTrack(trackIdx: Int, scale: MusicalScale): List<Pair<String, Int>> {
    if (trackIdx == 0) {
        return listOf("HI-HAT" to 42, "KICK" to 36)
    }
    val baseOctave = when (trackIdx) {
        1 -> 2
        2 -> 4
        else -> 3
    }
    val result = mutableListOf<Pair<String, Int>>()
    for (oct in baseOctave..(baseOctave + 1)) {
        for (interval in scale.intervals) {
            val midi = (oct + 1) * 12 + scale.rootMidi + interval
            if (midi <= 84 && result.size < 8) {
                val label = "${noteNames[midi % 12]}${midi / 12 - 1}"
                result.add(label to midi)
            }
        }
    }
    return result.reversed()
}

data class TrackInfo(val name: String, val color: Color)

val tracksInfo = listOf(
    TrackInfo("DRUMS", Color(0xFFFF4D6D)),
    TrackInfo("BASS", Color(0xFF4CC9F0)),
    TrackInfo("LEAD", Color(0xFF80ED99)),
    TrackInfo("PAD", Color(0xFFC77DFF))
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PulseStudioApp() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var isPlaying by remember { mutableStateOf(false) }
    var bpm by remember { mutableFloatStateOf(124f) }
    var scaleIndex by remember { mutableIntStateOf(0) }
    var currentStep by remember { mutableIntStateOf(0) }
    var showMixer by remember { mutableStateOf(false) }
    var saveStatusText by remember { mutableStateOf<String?>(null) }

    val activeScenes = remember { mutableStateListOf(0, 0, 0, -1) }
    val queuedScenes = remember { mutableStateListOf(-2, -2, -2, -2) }
    val trackVolumes = remember { mutableStateListOf(0.85f, 0.85f, 0.85f, 0.85f) }
    var sidechainAmount by remember { mutableFloatStateOf(0.45f) }

    val notes = remember { Array(4) { Array(4) { mutableStateListOf<Int>().apply { repeat(16) { add(-1) } } } } }
    val lengths = remember { Array(4) { Array(4) { mutableStateListOf<Int>().apply { repeat(16) { add(1) } } } } }
    val cutoffAuto = remember { Array(4) { Array(4) { mutableStateListOf<Float>().apply { repeat(16) { add(0.75f) } } } } }
    val sendAuto = remember { Array(4) { Array(4) { mutableStateListOf<Float>().apply { repeat(16) { add(0.0f) } } } } }

    fun syncAllToEngine() {
        AudioBridge.nativeSetBpm(bpm)
        AudioBridge.nativeSetSidechainAmount(sidechainAmount)
        for (t in 0 until 4) {
            AudioBridge.nativeSetTrackVolume(t, trackVolumes[t])
            for (s in 0 until 4) {
                for (step in 0 until 16) {
                    AudioBridge.nativeSetStepNote(t, s, step, notes[t][s][step], lengths[t][s][step])
                    AudioBridge.nativeSetStepAutomation(t, s, step, cutoffAuto[t][s][step], sendAuto[t][s][step])
                }
            }
        }
    }

    fun triggerSave() {
        val data = ProjectData(
            bpm = bpm,
            scaleIndex = scaleIndex,
            trackVolumes = FloatArray(4) { trackVolumes[it] },
            sidechainAmount = sidechainAmount,
            notes = Array(4) { t -> Array(4) { s -> IntArray(16) { notes[t][s][it] } } },
            lengths = Array(4) { t -> Array(4) { s -> IntArray(16) { lengths[t][s][it] } } },
            cutoffAuto = Array(4) { t -> Array(4) { s -> FloatArray(16) { cutoffAuto[t][s][it] } } },
            sendAuto = Array(4) { t -> Array(4) { s -> FloatArray(16) { sendAuto[t][s][it] } } }
        )
        ProjectStorage.save(context, data)
        saveStatusText = "Сохранено"
    }

    LaunchedEffect(Unit) {
        val saved = ProjectStorage.load(context)
        if (saved != null) {
            bpm = saved.bpm
            scaleIndex = saved.scaleIndex.coerceIn(0, availableScales.lastIndex)
            sidechainAmount = saved.sidechainAmount
            for (t in 0 until 4) {
                trackVolumes[t] = saved.trackVolumes[t]
                for (s in 0 until 4) {
                    for (step in 0 until 16) {
                        notes[t][s][step] = saved.notes[t][s][step]
                        lengths[t][s][step] = saved.lengths[t][s][step]
                        cutoffAuto[t][s][step] = saved.cutoffAuto[t][s][step]
                        sendAuto[t][s][step] = saved.sendAuto[t][s][step]
                    }
                }
            }
        } else {
            notes[0][0][0] = 36; notes[0][0][2] = 42; notes[0][0][4] = 36; notes[0][0][6] = 42
            notes[0][0][8] = 36; notes[0][0][10] = 42; notes[0][0][12] = 36; notes[0][0][14] = 42

            notes[1][0][0] = 41; lengths[1][0][0] = 2
            notes[1][0][3] = 41; lengths[1][0][3] = 2
            notes[1][0][6] = 44; lengths[1][0][6] = 2
            notes[1][0][8] = 46; lengths[1][0][8] = 2
            notes[1][0][11] = 44; lengths[1][0][11] = 2
            notes[1][0][14] = 48; lengths[1][0][14] = 2

            notes[2][0][0] = 65; lengths[2][0][0] = 3
            notes[2][0][4] = 68; lengths[2][0][4] = 2
            notes[2][0][6] = 72; lengths[2][0][6] = 3
            notes[2][0][10] = 70; lengths[2][0][10] = 2
            notes[2][0][12] = 68; lengths[2][0][12] = 3

            notes[3][0][0] = 60; lengths[3][0][0] = 8
            notes[3][0][8] = 65; lengths[3][0][8] = 8

            for (t in 2..3) {
                for (step in 0 until 16) sendAuto[t][0][step] = 0.35f
            }
        }
        syncAllToEngine()
    }

    LaunchedEffect(saveStatusText) {
        if (saveStatusText != null) {
            delay(1500L)
            saveStatusText = null
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentStep = AudioBridge.nativeGetCurrentStep()
            for (t in 0 until 4) {
                activeScenes[t] = AudioBridge.nativeGetActiveScene(t)
                queuedScenes[t] = AudioBridge.nativeGetQueuedScene(t)
            }
            delay(16L)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val queueAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(260, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "queueBlink"
    )

    var editingCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val currentScale = availableScales[scaleIndex]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF1A1A22))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    isPlaying = !isPlaying
                    AudioBridge.nativeSetPlaying(isPlaying)
                    if (!isPlaying) {
                        for (t in 0 until 4) queuedScenes[t] = -2
                    }
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                modifier = Modifier
                    .size(44.dp)
                    .background(if (isPlaying) Color(0xFFFF4D6D) else Color(0xFF80ED99), CircleShape)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.Black
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    bpm = (bpm - 2f).coerceAtLeast(60f)
                    AudioBridge.nativeSetBpm(bpm)
                    triggerSave()
                }) {
                    Icon(Icons.Default.Remove, contentDescription = "-", tint = Color.White)
                }
                Text(
                    text = "${bpm.toInt()}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                IconButton(onClick = {
                    bpm = (bpm + 2f).coerceAtMost(200f)
                    AudioBridge.nativeSetBpm(bpm)
                    triggerSave()
                }) {
                    Icon(Icons.Default.Add, contentDescription = "+", tint = Color.White)
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF262633))
                    .clickable {
                        scaleIndex = (scaleIndex + 1) % availableScales.size
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        triggerSave()
                    }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = currentScale.name,
                    color = Color(0xFF4CC9F0),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }

            IconButton(
                onClick = {
                    showMixer = !showMixer
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                modifier = Modifier
                    .size(40.dp)
                    .background(if (showMixer) Color(0xFF80ED99).copy(alpha = 0.2f) else Color.Transparent, RoundedCornerShape(10.dp))
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Mixer",
                    tint = if (showMixer) Color(0xFF80ED99) else Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (step in 0 until 16) {
                val isCurrent = isPlaying && currentStep == step
                val isBeat = step % 4 == 0
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            when {
                                isCurrent -> Color.White
                                isBeat -> Color(0xFF3E3E4E)
                                else -> Color(0xFF22222B)
                            }
                        )
                )
            }
        }

        if (showMixer) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF181820))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("МИКШЕР И САЙДЧЕЙН", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    if (saveStatusText != null) {
                        Text(saveStatusText!!, color = Color(0xFF80ED99), fontSize = 11.sp)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("PUMP (SC)", color = Color(0xFFFF4D6D), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                    Slider(
                        value = sidechainAmount,
                        onValueChange = {
                            sidechainAmount = it
                            AudioBridge.nativeSetSidechainAmount(it)
                        },
                        onValueChangeFinished = { triggerSave() },
                        modifier = Modifier.weight(1f).height(28.dp)
                    )
                }

                for (t in 0 until 4) {
                    val info = tracksInfo[t]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(info.name, color = info.color, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                        Slider(
                            value = trackVolumes[t],
                            onValueChange = {
                                trackVolumes[t] = it
                                AudioBridge.nativeSetTrackVolume(t, it)
                            },
                            onValueChangeFinished = { triggerSave() },
                            valueRange = 0f..1.1f,
                            modifier = Modifier.weight(1f).height(28.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val cell = editingCell
        if (cell == null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "ТАП — ОЧЕРЕДЬ ПО ТАКТАМ • УДЕРЖАНИЕ — НОТЫ",
                    color = Color(0xFF6E6E80),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (saveStatusText != null && !showMixer) {
                    Text(saveStatusText!!, color = Color(0xFF80ED99), fontSize = 10.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tracksInfo.forEach { info ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(info.color.copy(alpha = 0.15f))
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(info.name, color = info.color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (sceneIdx in 0 until 4) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (trackIdx in 0 until 4) {
                            val info = tracksInfo[trackIdx]
                            val isActive = activeScenes[trackIdx] == sceneIdx
                            val isQueuedToStart = queuedScenes[trackIdx] == sceneIdx
                            val isQueuedToStop = isActive && queuedScenes[trackIdx] == -1
                            val hasNotes = notes[trackIdx][sceneIdx].any { it >= 0 }

                            val cellAlpha = if (isQueuedToStart || isQueuedToStop) queueAlpha else 1f

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .alpha(cellAlpha)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        when {
                                            isActive -> info.color
                                            isQueuedToStart -> info.color.copy(alpha = 0.65f)
                                            hasNotes -> info.color.copy(alpha = 0.22f)
                                            else -> Color(0xFF1A1A22)
                                        }
                                    )
                                    .border(
                                        width = if (isActive || isQueuedToStart) 2.dp else 1.dp,
                                        color = when {
                                            isQueuedToStart -> Color(0xFF80ED99)
                                            isQueuedToStop -> Color(0xFFFF4D6D)
                                            isActive -> Color.White
                                            else -> Color(0xFF2A2A35)
                                        },
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            val target = if (isActive) -1 else sceneIdx
                                            AudioBridge.nativeQueueScene(trackIdx, target)
                                            activeScenes[trackIdx] = AudioBridge.nativeGetActiveScene(trackIdx)
                                            queuedScenes[trackIdx] = AudioBridge.nativeGetQueuedScene(trackIdx)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            editingCell = trackIdx to sceneIdx
                                        }
                                    )
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "S${sceneIdx + 1}",
                                    color = if (isActive) Color.Black else Color.White.copy(alpha = 0.75f),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.align(Alignment.TopStart)
                                )

                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Edit",
                                    tint = if (isActive) Color.Black.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .align(Alignment.BottomEnd)
                                        .clickable { editingCell = trackIdx to sceneIdx }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val (trackIdx, sceneIdx) = cell
            val info = tracksInfo[trackIdx]
            val trackNotes = remember(trackIdx, scaleIndex) { buildNotesForTrack(trackIdx, currentScale) }

            val stepNotes = notes[trackIdx][sceneIdx]
            val stepLens = lengths[trackIdx][sceneIdx]
            val stepCutoff = cutoffAuto[trackIdx][sceneIdx]
            val stepSend = sendAuto[trackIdx][sceneIdx]

            var noteLengthSetting by remember { mutableIntStateOf(if (trackIdx == 0) 1 else 2) }
            var autoMode by remember { mutableIntStateOf(0) }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        triggerSave()
                        editingCell = null
                    }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Text(
                        text = "${info.name} • S${sceneIdx + 1}",
                        color = info.color,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }

                if (trackIdx > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1F1F28))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("LEN: ", color = Color(0xFF8E8E9E), fontSize = 11.sp)
                        listOf(1, 2, 4, 8).forEach { lenOpt ->
                            Text(
                                text = "$lenOpt",
                                color = if (noteLengthSetting == lenOpt) info.color else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clickable { noteLengthSetting = lenOpt }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                TextButton(onClick = {
                    for (i in 0 until 16) {
                        stepNotes[i] = -1
                        stepLens[i] = 1
                        AudioBridge.nativeSetStepNote(trackIdx, sceneIdx, i, -1, 1)
                    }
                    triggerSave()
                }) {
                    Text("Сброс", color = Color(0xFFFF4D6D), fontSize = 12.sp)
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.68f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF16161D))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                trackNotes.forEach { (noteName, midiVal) ->
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = noteName,
                            color = Color(0xFF8E8E9E),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(36.dp)
                        )

                        for (step in 0 until 16) {
                            val isHead = stepNotes[step] == midiVal
                            val isTail = (1..7).any { offset ->
                                val prev = step - offset
                                prev >= 0 && stepNotes[prev] == midiVal && stepLens[prev] > offset
                            }
                            val isCurrent = isPlaying && currentStep == step
                            val isGroupStart = step % 4 == 0

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        when {
                                            isHead -> info.color
                                            isTail -> info.color.copy(alpha = 0.55f)
                                            isCurrent -> Color.White.copy(alpha = 0.25f)
                                            isGroupStart -> Color(0xFF282834)
                                            else -> Color(0xFF1F1F28)
                                        }
                                    )
                                    .clickable {
                                        val newNote = if (isHead) -1 else midiVal
                                        val newLen = if (isHead) 1 else noteLengthSetting
                                        stepNotes[step] = newNote
                                        stepLens[step] = newLen
                                        AudioBridge.nativeSetStepNote(trackIdx, sceneIdx, step, newNote, newLen)
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .weight(0.32f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF16161D))
                    .padding(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("АВТОМАТИЗАЦИЯ (ПРОВЕДИ ПАЛЬЦЕМ)", color = Color(0xFF8E8E9E), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "FILTER",
                            color = if (autoMode == 0) Color(0xFF4CC9F0) else Color(0xFF6E6E80),
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { autoMode = 0 }
                        )
                        Text(
                            text = "DELAY FX",
                            color = if (autoMode == 1) Color(0xFFC77DFF) else Color(0xFF6E6E80),
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { autoMode = 1 }
                        )
                    }
                }

                val targetArray = if (autoMode == 0) stepCutoff else stepSend
                val barColor = if (autoMode == 0) Color(0xFF4CC9F0) else Color(0xFFC77DFF)

                fun updateAutomationAt(offset: Offset, width: Float, height: Float) {
                    if (width <= 0f || height <= 0f) return
                    val step = ((offset.x / width) * 16f).toInt().coerceIn(0, 15)
                    val normVal = (1f - (offset.y / height)).coerceIn(0.05f, 1.0f)
                    targetArray[step] = normVal
                    AudioBridge.nativeSetStepAutomation(
                        trackIdx, sceneIdx, step,
                        stepCutoff[step], stepSend[step]
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(trackIdx, sceneIdx, autoMode) {
                            detectTapGestures { offset ->
                                updateAutomationAt(offset, size.width.toFloat(), size.height.toFloat())
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        .pointerInput(trackIdx, sceneIdx, autoMode) {
                            detectDragGestures { change, _ ->
                                updateAutomationAt(change.position, size.width.toFloat(), size.height.toFloat())
                            }
                        }
                ) {
                    val colWidth = size.width / 16f
                    for (step in 0 until 16) {
                        val valNorm = targetArray[step]
                        val barHeight = size.height * valNorm
                        val isCur = isPlaying && currentStep == step

                        drawRect(
                            color = if (step % 4 == 0) Color(0xFF242430) else Color(0xFF1D1D26),
                            topLeft = Offset(step * colWidth + 2f, 0f),
                            size = Size(colWidth - 4f, size.height)
                        )
                        drawRect(
                            color = if (isCur) Color.White else barColor.copy(alpha = 0.85f),
                            topLeft = Offset(step * colWidth + 2f, size.height - barHeight),
                            size = Size(colWidth - 4f, barHeight)
                        )
                    }
                }
            }
        }
    }
}
