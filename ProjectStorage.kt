package com.example.pulsestudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ProjectData(
    val bpm: Float,
    val scaleIndex: Int,
    val trackVolumes: FloatArray,
    val sidechainAmount: Float,
    val notes: Array<Array<IntArray>>,
    val lengths: Array<Array<IntArray>>,
    val cutoffAuto: Array<Array<FloatArray>>,
    val sendAuto: Array<Array<FloatArray>>
)

object ProjectStorage {
    private const val FILE_NAME = "pulse_project_autosave.json"

    fun save(context: Context, data: ProjectData) {
        try {
            val root = JSONObject()
            root.put("bpm", data.bpm.toDouble())
            root.put("scaleIndex", data.scaleIndex)
            root.put("sidechainAmount", data.sidechainAmount.toDouble())

            val vols = JSONArray()
            data.trackVolumes.forEach { vols.put(it.toDouble()) }
            root.put("trackVolumes", vols)

            val tracksArr = JSONArray()
            for (t in 0 until 4) {
                val scenesArr = JSONArray()
                for (s in 0 until 4) {
                    val stepsArr = JSONArray()
                    for (step in 0 until 16) {
                        val stepObj = JSONObject()
                        stepObj.put("n", data.notes[t][s][step])
                        stepObj.put("l", data.lengths[t][s][step])
                        stepObj.put("c", data.cutoffAuto[t][s][step].toDouble())
                        stepObj.put("f", data.sendAuto[t][s][step].toDouble())
                        stepsArr.put(stepObj)
                    }
                    scenesArr.put(stepsArr)
                }
                tracksArr.put(scenesArr)
            }
            root.put("tracks", tracksArr)

            File(context.filesDir, FILE_NAME).writeText(root.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun load(context: Context): ProjectData? {
        return try {
            val file = File(context.filesDir, FILE_NAME)
            if (!file.exists()) return null
            val root = JSONObject(file.readText())

            val bpm = root.optDouble("bpm", 124.0).toFloat()
            val scaleIndex = root.optInt("scaleIndex", 0)
            val sidechainAmount = root.optDouble("sidechainAmount", 0.45).toFloat()

            val volsJson = root.optJSONArray("trackVolumes")
            val trackVolumes = FloatArray(4) { i ->
                volsJson?.optDouble(i, 0.85)?.toFloat() ?: 0.85f
            }

            val notes = Array(4) { Array(4) { IntArray(16) { -1 } } }
            val lengths = Array(4) { Array(4) { IntArray(16) { 1 } } }
            val cutoffAuto = Array(4) { Array(4) { FloatArray(16) { 0.75f } } }
            val sendAuto = Array(4) { Array(4) { FloatArray(16) { 0.0f } } }

            val tracksArr = root.getJSONArray("tracks")
            for (t in 0 until 4) {
                val scenesArr = tracksArr.getJSONArray(t)
                for (s in 0 until 4) {
                    val stepsArr = scenesArr.getJSONArray(s)
                    for (step in 0 until 16) {
                        val stepObj = stepsArr.getJSONObject(step)
                        notes[t][s][step] = stepObj.optInt("n", -1)
                        lengths[t][s][step] = stepObj.optInt("l", 1)
                        cutoffAuto[t][s][step] = stepObj.optDouble("c", 0.75).toFloat()
                        sendAuto[t][s][step] = stepObj.optDouble("f", 0.0).toFloat()
                    }
                }
            }

            ProjectData(bpm, scaleIndex, trackVolumes, sidechainAmount, notes, lengths, cutoffAuto, sendAuto)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
