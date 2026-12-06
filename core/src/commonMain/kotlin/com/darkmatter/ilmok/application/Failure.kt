package com.darkmatter.ilmok.application

enum class Failure {
    Operation, Connect, CredentialRead, CredentialWrite, Popup, Reassigned, SummaryDisabled, PromptConflict, CliMissing, CliTimeout, CliAuth, CliExit, CliEmpty, AsanaAuth, AsanaForbidden, AsanaLimit, AsanaHttp, Pagination, Network, SummaryBusy,
    LocalDatabaseRead
}

class AppFailure(val reason: Failure, val argument: String? = null) : Exception(reason.name)
