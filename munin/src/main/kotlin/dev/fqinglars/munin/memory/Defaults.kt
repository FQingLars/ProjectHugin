package dev.fqinglars.munin.memory

import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.IdGenerator
import java.time.Instant
import java.util.UUID

object SystemClock : Clock {
    override fun now(): Instant = Instant.now()
}

object UuidIdGenerator : IdGenerator {
    override fun next(): String = UUID.randomUUID().toString()
}
