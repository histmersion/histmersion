package com.histmersion
package domain.automation.agents

import java.time.Instant
import io.github.iltotore.iron.constraint.any.Pure

final case class AgentStateRecord(value: AgentStateRecord.Value, updatedAt: Instant)

object AgentStateRecord:
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Value = Value.T
  object Value extends Newtype[String, Pure]
