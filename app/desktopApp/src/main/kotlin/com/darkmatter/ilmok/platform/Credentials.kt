package com.darkmatter.ilmok.platform

import com.github.javakeyring.Keyring

interface Credentials {
    fun get(account: String): String
    fun save(account: String, token: String)
}

object SystemCredentials : Credentials {
    override fun get(account: String): String = Keyring.create().use { it.getPassword("Ilmok.Asana", account) }
    override fun save(account: String, token: String) = Keyring.create().use { it.setPassword("Ilmok.Asana", account, token) }
}
