package com.histmersion.canary.capability

import scala.caps.SharedCapability

final class Http extends SharedCapability:
  def get(url: String): String = url
