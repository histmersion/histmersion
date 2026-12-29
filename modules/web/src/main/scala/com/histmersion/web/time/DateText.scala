package com.histmersion
package web.time

import kernel.Refusal
import kernel.boundary.dom.DomText

import java.time.{Instant, LocalDate, ZoneOffset}

object DateText:
  given date: DomText[LocalDate]:
    def write(value: LocalDate): String = value.toString
    def read(text: String): Either[Refusal.Reason, LocalDate] =
      summon[DomText[Instant]]
        .read(s"${text.trim}T00:00:00Z")
        .map(_.atOffset(ZoneOffset.UTC).toLocalDate)
