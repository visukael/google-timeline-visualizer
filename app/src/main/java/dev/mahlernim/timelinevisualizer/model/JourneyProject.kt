package dev.mahlernim.timelinevisualizer.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.time.Instant

data class ProjectMetadata(
    val id: String,
    val title: String,
    val createdAtMillis: Long,
)

data class JourneyProject(
    val metadata: ProjectMetadata,
    val points: List<GeoPoint>
)

class ProjectStore(private val context: Context) {
    private val baseDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val indexFile = File(baseDir, "projects_metadata.json")

    @Synchronized
    fun list(): List<ProjectMetadata> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val content = indexFile.readText()
            val array = JSONArray(content)
            val list = mutableListOf<ProjectMetadata>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    ProjectMetadata(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        createdAtMillis = obj.getLong("createdAtMillis")
                    )
                )
            }
            list.sortedByDescending { it.createdAtMillis }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun load(id: String): JourneyProject? {
        val meta = list().firstOrNull { it.id == id } ?: return null
        val dataFile = File(baseDir, "$id.bin")
        if (!dataFile.exists()) return null
        return try {
            val points = mutableListOf<GeoPoint>()
            DataInputStream(dataFile.inputStream().buffered()).use { input ->
                val count = input.readInt()
                repeat(count) {
                    val instant = Instant.ofEpochMilli(input.readLong())
                    val latitude = input.readDouble()
                    val longitude = input.readDouble()
                    val isStop = input.readBoolean()
                    val isUserCreated = input.readBoolean()
                    points.add(GeoPoint(instant, latitude, longitude, isStop, isUserCreated))
                }
            }
            JourneyProject(meta, points)
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun save(project: JourneyProject) {
        val dataFile = File(baseDir, "${project.metadata.id}.bin")
        try {
            DataOutputStream(dataFile.outputStream().buffered()).use { output ->
                output.writeInt(project.points.size)
                project.points.forEach { p ->
                    output.writeLong(p.instant.toEpochMilli())
                    output.writeDouble(p.latitude)
                    output.writeDouble(p.longitude)
                    output.writeBoolean(p.isStop)
                    output.writeBoolean(p.isUserCreated)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val currentList = list().filterNot { it.id == project.metadata.id }.toMutableList()
        currentList.add(project.metadata)
        saveIndex(currentList)
    }

    @Synchronized
    fun delete(id: String) {
        val dataFile = File(baseDir, "$id.bin")
        if (dataFile.exists()) dataFile.delete()
        val currentList = list().filterNot { it.id == id }
        saveIndex(currentList)
    }

    private fun saveIndex(list: List<ProjectMetadata>) {
        try {
            val array = JSONArray()
            list.forEach { meta ->
                val obj = JSONObject().apply {
                    put("id", meta.id)
                    put("title", meta.title)
                    put("createdAtMillis", meta.createdAtMillis)
                }
                array.put(obj)
            }
            indexFile.writeText(array.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
