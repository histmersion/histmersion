package com.histmersion
package domain.automation.data

import domain.automation.subjects.{Goal, Subject}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.Record

trait AutomationReferences:
  def uid(kind: Goal.Link.Kind, ref: Subject): Either[Problems, Option[Id[Record]]]
