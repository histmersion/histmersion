package com.histmersion.util.http

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Url = Url.T

object Url extends Newtype[String, Pure]:
  extension (url: Url) private[http] def text: String = unwrap(url)
  private[http] def of(text: String): Url = carry(text)
