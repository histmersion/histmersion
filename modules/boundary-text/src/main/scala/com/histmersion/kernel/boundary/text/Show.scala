package com.histmersion.kernel.boundary.text

import com.histmersion.kernel.Newtype
import java.time.{Instant, LocalDate}
import java.util.UUID

trait Show[A]:
  def show(value: A): String

object Show:
  given lifted: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: Show[A]) => Show[T] =
    newtype => base.show(lift.raw(newtype))

  given string: Show[String] = text => text
  given int: Show[Int] = number => number.toString
  given long: Show[Long] = number => number.toString
  given double: Show[Double] = number =>
    val written = number.toString
    if number.isWhole && !number.isInfinite && written.forall(char => char.isDigit || char == '-') then s"$written.0"
    else written
  given boolean: Show[Boolean] = truth => truth.toString
  given instant: Show[Instant] = moment => moment.toString
  given uuid: Show[UUID] = id => id.toString
  given localDate: Show[LocalDate] = day => day.toString

  extension [A](value: A)(using instance: Show[A]) def shown: String = instance.show(value)
