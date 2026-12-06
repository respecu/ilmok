package com.darkmatter.ilmok.adapters.asana

import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.asana.AsanaFields
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.plugins.*
import io.ktor.client.engine.cio.*
import io.ktor.http.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import java.util.concurrent.atomic.AtomicLong

private const val Fields = "gid,name,completed,assignee.gid,memberships.project.gid,memberships.section.gid,memberships.section.name,due_on,permalink_url"
private const val TaskFields = "$Fields,tags.gid,tags.name,resource_subtype,parent.gid"
private const val CustomFields = "custom_fields.gid,custom_fields.name,custom_fields.resource_subtype,custom_fields.display_value," +
    "custom_fields.enum_value.gid,custom_fields.enum_value.name,custom_fields.multi_enum_values.gid,custom_fields.multi_enum_values.name," +
    "custom_fields.text_value,custom_fields.number_value,custom_fields.date_value,custom_fields.people_value.gid," +
    "custom_fields.people_value.name,custom_fields.reference_value.gid,custom_fields.reference_value.name"

private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull
private fun JsonObject.ref() = Ref(getValue("gid").jsonPrimitive.content, getValue("name").jsonPrimitive.content)
private fun JsonObject.obj(key: String) = this[key] as? JsonObject

class AsanaSource(
    private val token: String,
    private val base: String = "https://app.asana.com/api/1.0",
    private val http: HttpClient = HttpClient(CIO) {
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = 45_000 }
    },
) : IssueSource, AutoCloseable {
    private val resumeAt = AtomicLong()

    private suspend fun request(path: String, fields: String, paged: Boolean = false, offset: String? = null): JsonObject {
        while (true) {
            val wait = resumeAt.get() - System.currentTimeMillis()
            if (wait <= 0) break
            delay(wait)
        }
        val response = http.get(base + path) {
            bearerAuth(token)
            parameter("opt_fields", fields)
            if (paged) parameter("limit", 100)
            if (offset != null) parameter("offset", offset)
        }
        when (response.status.value) {
            401 -> throw AppFailure(Failure.AsanaAuth)
            403 -> throw AppFailure(Failure.AsanaForbidden)
            429 -> {
                val seconds = response.headers["Retry-After"]?.toLongOrNull()?.coerceIn(1, 86400) ?: 60
                resumeAt.accumulateAndGet(System.currentTimeMillis() + seconds * 1000, ::maxOf)
                throw AppFailure(Failure.AsanaLimit, seconds.toString())
            }
        }
        if (!response.status.isSuccess()) throw AppFailure(Failure.AsanaHttp, response.status.value.toString())
        return Json.parseToJsonElement(response.body<String>()).jsonObject
    }

    private suspend fun <T> pages(path: String, fields: String, parse: (JsonObject) -> T): List<T> = buildList {
        var offset: String? = null
        val offsets = mutableSetOf<String>()
        do {
            val page = request(path, fields, true, offset)
            page.getValue("data").jsonArray.forEach { add(parse(it.jsonObject)) }
            offset = page["next_page"]?.takeUnless { it == JsonNull }?.jsonObject?.getValue("offset")?.jsonPrimitive?.content
            if (offset != null && !offsets.add(offset)) throw AppFailure(Failure.Pagination)
        } while (offset != null)
    }

    override suspend fun me() = request("/users/me", "gid,name").getValue("data").jsonObject.ref()
    override suspend fun workspaces() = pages("/workspaces", "gid,name", JsonObject::ref)
    override suspend fun projects(workspace: String) = pages("/workspaces/$workspace/projects", "gid,name", JsonObject::ref)
    override suspend fun sections(project: String) = pages("/projects/$project/sections", "gid,name", JsonObject::ref)
    override suspend fun issues(project: String): List<Issue> {
        val path = "/projects/$project/tasks"
        return try {
            pages(path, "$TaskFields,$CustomFields", ::parseIssue)
        } catch (e: AppFailure) {
            if (e.reason != Failure.AsanaForbidden && !(e.reason == Failure.AsanaHttp && e.argument == "402")) throw e
            // Read the full snapshot again. Never commit a mixture of partial pages.
            pages(path, TaskFields, ::parseIssue)
        }
    }
    suspend fun projectWorkspace(project: String) = request("/projects/$project", "workspace.gid,workspace.name")
        .getValue("data").jsonObject.getValue("workspace").jsonObject.ref()

    override suspend fun detail(issue: String): Pair<Issue, String> {
        val data = request("/tasks/$issue", "$Fields,notes").getValue("data").jsonObject
        return parseIssue(data) to data.string("notes").orEmpty()
    }

    private fun parseIssue(data: JsonObject): Issue {
        val ref = data.ref()
        val memberships = data.getValue("memberships").jsonArray.associate {
            val member = it.jsonObject
            member.getValue("project").jsonObject.getValue("gid").jsonPrimitive.content to member.obj("section")?.ref()
        }
        return Issue(ref.id, ref.name, data.obj("assignee")?.string("gid"), data.getValue("completed").jsonPrimitive.boolean,
            memberships, data.string("due_on"), data.string("permalink_url") ?: "https://app.asana.com/0/0/${ref.id}", taskFields(data))
    }
    private fun taskFields(task: JsonObject): Map<String, IssueField> = buildMap {
        (task["tags"] as? JsonArray)?.let { put(AsanaFields.tags, IssueField("", namedValues(it))) }
        task.string("resource_subtype")?.let { put(AsanaFields.taskType, IssueField("", mapOf(it to it))) }
        if ("parent" in task) {
            val subtask = (task.obj("parent") != null).toString()
            put(AsanaFields.subtask, IssueField("", mapOf(subtask to subtask)))
        }
        for (element in task["custom_fields"] as? JsonArray ?: emptyList()) {
            val field = element as? JsonObject ?: continue
            val id = field.string("gid") ?: continue
            val name = field.string("name") ?: continue
            put(AsanaFields.custom(id), IssueField(name, customValues(field)))
        }
    }

    private fun namedValues(items: Iterable<JsonElement>) = buildMap {
        for (item in items) {
            val obj = item as? JsonObject ?: continue
            val id = obj.string("gid") ?: continue
            put(id, obj.string("name") ?: id)
        }
    }

    private fun customValues(field: JsonObject): Map<String, String> {
        val display = field.string("display_value")?.takeIf { it.isNotBlank() }
        val choices = when (field.string("resource_subtype")) {
            "enum" -> field.obj("enum_value")?.let { listOf(it) }
            "multi_enum" -> field["multi_enum_values"] as? JsonArray
            "people" -> field["people_value"] as? JsonArray
            "reference" -> field["reference_value"] as? JsonArray
            else -> null
        }
        if (choices != null) return namedValues(choices)
        val value = field.string("text_value") ?: field.string("number_value")
            ?: field.obj("date_value")?.let { it.string("date_time") ?: it.string("date") } ?: display
        return if (value.isNullOrBlank()) emptyMap() else mapOf(value to (display ?: value))
    }

    override fun close() = http.close()
}
