package com.histmersion
package kernel.boundary.dom

import kernel.Refusal

import java.time.Instant
import java.util.UUID

import scala.util.Try

trait DomText[A]:
  def write(value: A): String
  def read(text: String): Either[Refusal.Reason, A]

object DomText:
  private def parsed[A](parse: String -> Option[A], expected: String): DomText[A] = new DomText[A]:
    def write(value: A): String = value.toString
    def read(text: String): Either[Refusal.Reason, A] =
      parse(text).toRight(Refusal.Reason(s"expected $expected, found \"$text\""))

  given string: DomText[String]:
    def write(value: String): String = value
    def read(text: String): Either[Refusal.Reason, String] = Right(text)

  given int: DomText[Int] = parsed(_.toIntOption, "a whole number")
  given long: DomText[Long] = parsed(_.toLongOption, "a whole number")
  given double: DomText[Double] = parsed(_.toDoubleOption, "a number")
  given boolean: DomText[Boolean] = parsed(_.toBooleanOption, "true or false")
  given uuid: DomText[UUID] = parsed(text => Try(UUID.fromString(text)).toOption, "a UUID")
  given decimal: DomText[BigDecimal] = parsed(text => Try(BigDecimal(text)).toOption, "a decimal number")
  given instant: DomText[Instant] = parsed(text => Try(Instant.parse(text)).toOption, "an ISO instant")
