package com.darkmatter.ilmok.adapters.asana

import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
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
    override suspend fun issues(project: String) = pages("/projects/$project/tasks", Fields, ::parseIssue)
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
            memberships, data.string("due_on"), data.string("permalink_url") ?: "https://app.asana.com/0/0/${ref.id}")
    }
    override fun close() = http.close()
}
