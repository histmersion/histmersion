package com.histmersion.domain.library.canary

final class Printer

object Printer:
  trait Show[A]

  object Show:
    def derived[A]: Show[A] = new Show[A] {}

  def shows(asked: Option[Int]): Option[Show[Printer]] = asked.map(_ => Show.derived)
