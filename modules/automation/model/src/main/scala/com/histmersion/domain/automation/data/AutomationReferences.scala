package com.histmersion
package domain.automation.data

import domain.automation.subjects.{Goal, Subject}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.Record

trait AutomationReferences:
  def uids(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Id[Record]]]
