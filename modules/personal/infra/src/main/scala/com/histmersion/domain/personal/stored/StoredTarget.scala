package com.histmersion.domain.personal.stored

import com.histmersion.domain.personal.Target
import com.histmersion.util.identity.Reference
import java.util.Locale

enum StoredTarget(val item: Option[Reference.Kind]) derives CanEqual:
  case Source extends StoredTarget(Some(Reference.Kind.Source))
  case Article extends StoredTarget(Some(Reference.Kind.Article))
  case Event extends StoredTarget(Some(Reference.Kind.Event))
  case Place extends StoredTarget(Some(Reference.Kind.Place))
  case Picture extends StoredTarget(Some(Reference.Kind.Picture))
  case Goal extends StoredTarget(Some(Reference.Kind.Goal))
  case View extends StoredTarget(None)
  case Point extends StoredTarget(None)
  case Period extends StoredTarget(None)

  def wire: String = toString.toLowerCase(Locale.ROOT)

object StoredTarget:
  def of(wire: String): Option[StoredTarget] = values.find(stored => stored.wire == wire)

  def of(target: Target): StoredTarget = target match
    case Target.Item(kind, _, _) => item(kind)
    case Target.Point(_, _, _)   => Point
    case Target.View(_, _, _, _) => View
    case Target.Span(_)          => Period

  def item(kind: Reference.Kind): StoredTarget = kind match
    case Reference.Kind.Source  => Source
    case Reference.Kind.Article => Article
    case Reference.Kind.Event   => Event
    case Reference.Kind.Place   => Place
    case Reference.Kind.Picture => Picture
    case Reference.Kind.Goal    => Goal
