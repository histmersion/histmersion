package com.histmersion.util.database.canary

final class Carrier:
  def bound(names: List[String]): List[Boolean] = names.map(_ => ScopedValue.newInstance[String]().isBound)
