package com.histmersion.api.kernel.operation

trait Requires[P <: Permission](using named: Permission.Named[P]):
  final def permission: Permission.Name = named.name
