package com.histmersion
package kernel.boundary.http

import kernel.{Newtype, Secret}

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object SecretQuery:
  def revealed[N, V](name: N, value: Secret[V])(using
      nameText: Newtype.Lift[N, String, ?],
      valueText: Newtype.Lift[V, String, ?]
  ): (String, String) =
    (nameText.raw(name), valueText.raw(value.reveal(using Secret.Use())))

  def encoded[N, V](name: N, value: Secret[V])(using
      nameText: Newtype.Lift[N, String, ?],
      valueText: Newtype.Lift[V, String, ?]
  ): String =
    val (key, text) = revealed(name, value)
    s"${URLEncoder.encode(key, StandardCharsets.UTF_8)}=${URLEncoder.encode(text, StandardCharsets.UTF_8)}"
