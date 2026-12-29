package com.histmersion
package kernel.boundary.process

import kernel.{Newtype, Secret}

object SecretInput:
  def revealed[V](value: Secret[V])(using text: Newtype.Lift[V, String, ?]): String =
    text.raw(value.reveal(using Secret.Use()))
