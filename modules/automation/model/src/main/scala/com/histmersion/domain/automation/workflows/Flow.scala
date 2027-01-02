package com.histmersion
package domain.automation.workflows

import domain.automation.subjects.Approval
import domain.automation.worklists.QueueItem

final case class Flow(from: Flow.End, to: Flow.End) derives CanEqual

object Flow:
  enum End derives CanEqual:
    case Item(item: ManagerKindDefinition.Item)
    case Decision(kind: Approval.Kind)
    case List(list: QueueItem.List)
    case Scheduler

  enum Building derives CanEqual:
    case Radar, Shed, Library, Drafting, Board, Writer, Magnifier, Booth, Tray, Tower, Workshop

  final case class Sited(end: End, building: Building) derives CanEqual
