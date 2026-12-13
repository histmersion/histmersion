package com.histmersion
package kernel.boundary.json

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID
import java.util.regex.Pattern

type Uuid = Uuid.T

object Uuid extends Newtype[String, Pure]:
  private val canonical = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

  def parsed(value: Uuid): Option[UUID] =
    val text = unwrap(value).trim
    if !canonical.matcher(text).matches() then None
    else
      try Some(UUID.fromString(text))
      catch case _: IllegalArgumentException => None
