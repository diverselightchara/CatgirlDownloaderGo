// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.chararom.catgirldownloadergo

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

enum class Disguise(val label: String, val alias: String, val icon: String) {
    NONE("None", "Launcher", "ic_launcher"),
    CALCULATOR("Calculator", "CalculatorLauncher", "disguise_calculator"),
    CALENDAR("Calendar", "CalendarLauncher", "disguise_calendar"),
    CLOCK("Clock", "ClockLauncher", "disguise_clock")
}

object DisguisePolicy {
    fun validSecret(kind: Disguise, value: String): Boolean = when (kind) {
        Disguise.NONE -> true
        Disguise.CALCULATOR -> value.length in 4..12 && value.all { it in '0'..'9' }
        Disguise.CALENDAR -> runCatching { LocalDate.parse(value).let { it.year in 1..9999 && it.toString() == value } }.getOrDefault(false)
        Disguise.CLOCK -> value in (2..10).map { it.toString() }
    }
    fun unlock(kind: Disguise, secret: String, candidate: String): Boolean =
        kind != Disguise.NONE && validSecret(kind, secret) && secret == candidate

    // Deliberately small grammar. No scripting engine or executable input.
    fun calculate(expression: String): String = runCatching {
        require(expression.length in 1..64)
        val tokens = Regex("""(?:\d+(?:\.\d*)?|\.\d+)|[+*/-]""").findAll(expression).map { it.value }.toList()
        require(tokens.joinToString("") == expression && tokens.isNotEmpty())
        var index = 0
        fun number(): BigDecimal {
            var sign = BigDecimal.ONE
            if (tokens.getOrNull(index) == "-") { sign = sign.negate(); index++ }
            return tokens[index++].toBigDecimal().multiply(sign)
        }
        fun term(): BigDecimal {
            var value = number()
            while (tokens.getOrNull(index) in listOf("*", "/")) {
                val op = tokens[index++]; val rhs = number()
                value = if (op == "*") value.multiply(rhs, MathContext.DECIMAL64) else value.divide(rhs, MathContext.DECIMAL64)
            }
            return value
        }
        var result = term()
        while (index < tokens.size) {
            val op = tokens[index++]; require(op == "+" || op == "-")
            val rhs = term()
            result = if (op == "+") result.add(rhs) else result.subtract(rhs)
        }
        result.stripTrailingZeros().toPlainString().also { require(it.length <= 128) }
    }.getOrDefault("Error")
}
