package com.histmersion.kernel.boundary.http

import com.histmersion.kernel.{Newtype, Secret}
import sttp.model.Header

object SecretHeader:
  def revealed[N, V](name: N, value: Secret[V])(using
      nameText: Newtype.Lift[N, String, ?],
      valueText: Newtype.Lift[V, String, ?]
  ): Header =
    Header(nameText.raw(name), valueText.raw(value.reveal(using Secret.Use())))
