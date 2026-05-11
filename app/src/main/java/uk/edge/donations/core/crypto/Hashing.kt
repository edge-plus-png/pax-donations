package uk.edge.donations.core.crypto

import java.security.MessageDigest

fun sha256(value: String): String = MessageDigest
    .getInstance("SHA-256")
    .digest(value.toByteArray())
    .joinToString(separator = "") { byte -> "%02x".format(byte) }
