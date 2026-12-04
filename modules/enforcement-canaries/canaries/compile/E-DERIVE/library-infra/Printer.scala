package com.histmersion.domain.library.canary

final class Printer

object Printer:
  trait Show[A]

  object Show:
    def derived[A]: Show[A] = new Show[A] {}

  given Show[Printer] = Show.derived
