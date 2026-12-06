package com.histmersion.server.canary

import java.util.Base64

final class Material(bytes: Array[Byte]):
  def written: String = Base64.getEncoder.encodeToString(bytes)
