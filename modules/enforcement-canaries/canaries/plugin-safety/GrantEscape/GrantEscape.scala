package com.histmersion.plugins.fetchers

final class GrantEscape:
  def read: () => String = GrantEscape.lend(grant => () => grant.read)

object GrantEscape:
  trait Authority:
    def read: String

  def lend[A](use: Authority^ => A): A = use(new Authority:
    def read: String = "value")
