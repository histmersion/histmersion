package com.histmersion
package domain

import com.histmersion.UserId
import com.histmersion.domain.automation.Run

enum Caller:
  case Person(user: UserId, role: Caller.Role)
  case Automation(run: Run.Id)

  def person: Option[UserId] = this match
    case Person(user, _) => Some(user)
    case Automation(_)   => None

object Caller:

  enum Role:
    case Reader, Contributor, Researcher, Admin

    def includes(other: Role): Boolean = ordinal >= other.ordinal

  val Local: Person = Person(UserId.Local, Role.Admin)
