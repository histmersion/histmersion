package com.histmersion
package domain

object Aliases:
  export Status.Wire as Key
  def bridged(s: Slug): Key = Key(s.value)
  def built(raw: String): Option[Key] = Key.option(raw)
  def fixed: Key = Key("fixed")
  def shown(k: Key): String = k.value
