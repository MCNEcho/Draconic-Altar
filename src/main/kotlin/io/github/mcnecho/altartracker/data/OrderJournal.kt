package io.github.mcnecho.altartracker.data

import io.github.mcnecho.altartracker.core.OrderTracker
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readLines

/** `orders.jsonl`: your dragon-fragment buy orders and when they filled, append-only like sessions. */
@Serializable
sealed interface OrderLine {
    @Serializable @SerialName("order")
    data class Placed(val time: Long, val item: String, val amount: Int, val coins: Double, val predictedMin: Double? = null, val weekVolume: Long = 0) : OrderLine

    @Serializable @SerialName("claimed")
    data class Claimed(val time: Long, val item: String, val amount: Int, val unit: Double) : OrderLine

    @Serializable @SerialName("filled")
    data class Filled(val time: Long, val item: String, val amount: Int) : OrderLine
}

class OrderJournal(private val file: Path) {
    fun append(line: OrderLine) = Storage.appendLines(file, listOf(SessionJournal.json.encodeToString(OrderLine.serializer(), line)))

    /** Replays the file into a tracker. Unreadable lines are skipped. */
    fun load(now: Long): OrderTracker {
        val t = OrderTracker()
        if (!file.exists()) return t
        for (raw in file.readLines()) {
            if (raw.isBlank()) continue
            when (val l = runCatching { SessionJournal.json.decodeFromString(OrderLine.serializer(), raw) }.getOrNull()) {
                is OrderLine.Placed -> t.placed(OrderTracker.Open(l.item, l.amount, l.time, l.predictedMin, l.weekVolume, l.coins / l.amount))
                is OrderLine.Claimed -> t.claimed(l.item, l.amount, l.unit, l.time)
                is OrderLine.Filled -> t.filled(l.item, l.amount, l.time)
                null -> Unit
            }
        }
        t.expire(now)
        return t
    }
}
