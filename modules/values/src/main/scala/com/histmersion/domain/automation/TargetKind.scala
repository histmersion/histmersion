package com.histmersion
package domain.automation

import io.github.iltotore.iron.constraint.any.Pure
enum TargetKind(val wire: TargetKind.Wire):
  case Source extends TargetKind(TargetKind.Wire("source"))
  case Article extends TargetKind(TargetKind.Wire("article"))
  case Goal extends TargetKind(TargetKind.Wire("goal"))
  case Manager extends TargetKind(TargetKind.Wire("manager"))

object TargetKind:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

  def parse(s: Wire): Option[TargetKind] = values.find(_.wire == s.normalised)
