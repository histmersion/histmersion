package com.histmersion.api.jobs

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class InitPlan(
    gazetteer: InitPlan.Gazetteer,
    periodPresets: InitPlan.Presets,
    fetch: Vector[InitPlan.Fetch],
    check: InitPlan.Check
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object InitPlan:
  type Gazetteer = Gazetteer.T
  object Gazetteer extends Newtype[Boolean, Pure]:
    private[jobs] def lifted(raw: Boolean): Gazetteer = carry(raw)
    private[jobs] def rawOf(value: Gazetteer.T): Boolean = unwrap(value)

  type Presets = Presets.T
  object Presets extends Newtype[Boolean, Pure]:
    private[jobs] def lifted(raw: Boolean): Presets = carry(raw)
    private[jobs] def rawOf(value: Presets.T): Boolean = unwrap(value)

  type Fetch = Fetch.T
  object Fetch extends Newtype[String, Pure]

  type Check = Check.T
  object Check extends Newtype[Boolean, Pure]:
    private[jobs] def lifted(raw: Boolean): Check = carry(raw)
    private[jobs] def rawOf(value: Check.T): Boolean = unwrap(value)
