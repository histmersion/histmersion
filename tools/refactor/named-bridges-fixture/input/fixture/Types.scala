package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

type Year = Year.T
object Year extends Newtype[Long, Pure]:
  extension (y: Year) def asAstronomical: Calendar.Astronomical = Calendar.Astronomical(y.value)

object Calendar:
  type Astronomical = Astronomical.T
  object Astronomical extends Newtype[Long, Pure]:
    extension (a: Astronomical) def asYear: Year = Year(a.value)
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    def ofNote(note: Note): Label = Label(s"$note")
  type Note = Note.T
  object Note extends Newtype[String, Pure]

object Uses:
  def plain(a: Calendar.Astronomical): Year = Year(a.value)
  def assumed(a: Calendar.Astronomical): Year = Year.assume(a.value)
  def computed(a: Long): Year = Year(Calendar.Astronomical(a + 1).value)
  def nested(as: List[Calendar.Astronomical]): List[Year] = as.map(_.value).map(Year(_))
  def lambda(as: List[Calendar.Astronomical]): List[Year] = as.map(a => Year(a.value))
  def twice(a: Calendar.Astronomical): Calendar.Astronomical = Calendar.Astronomical(Year(a.value).value)
  def other(l: Calendar.Label): Calendar.Label = Calendar.Label(l.value)
  def aliased(y: Year): Era.Point = Era.Point(y.value)
  def noted(n: Calendar.Note): Calendar.Label = Calendar.Label(n.value)
  def notedApply(n: Calendar.Note): Calendar.Label = Calendar.Label.apply(n.value)
  def notesKept(l: Calendar.Label): Calendar.Label = Calendar.Label(l.value)

object Era:
  export Calendar.Astronomical as Point
