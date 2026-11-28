package com.histmersion
package server

import com.histmersion.api.ApiCitekey
import com.histmersion.domain.{Slug, Status}

object Keys:
  export Status.Wire as Key

final class AliasControllers:
  def key(raw: ApiCitekey): Keys.Key = Keys.Key(raw.value)
  def checked(raw: String): Option[Keys.Key] = Keys.Key.option(raw)
  def all(raws: List[String]): List[Keys.Key] = raws.flatMap(Keys.Key.option)
  def shown(k: Keys.Key): String = k.value
  def slugOf(k: Keys.Key): Either[String, Slug] = Slug.either(k.value)
