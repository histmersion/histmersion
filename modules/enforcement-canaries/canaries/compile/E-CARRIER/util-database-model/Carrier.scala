package com.histmersion.util.database.canary

final class Carrier:
  def slot(): ScopedValue[String] = ScopedValue.newInstance[String]()
