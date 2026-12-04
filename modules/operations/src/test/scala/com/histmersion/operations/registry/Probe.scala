package com.histmersion.operations.registry

enum Probe[I, O]:
  case Everywhere extends Probe[Unit, Unit]
  case McpOnly extends Probe[Unit, Unit]
