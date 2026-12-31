package com.histmersion
package server

import domain.automation.agents.RunSelection
import domain.automation.models.{ModelPicker, PlanRefresh}

import scala.caps.SharedCapability

final class ModelChoiceWiring(val plans: PlanRefresh, val picker: ModelPicker, val selection: RunSelection)
    extends SharedCapability
