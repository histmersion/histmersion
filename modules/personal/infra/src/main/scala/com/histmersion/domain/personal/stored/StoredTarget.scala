package com.histmersion.domain.personal.stored

import com.histmersion.domain.personal.Target
import java.util.Locale

enum StoredTarget(val item: Option[Target.Kind]) derives CanEqual:
  case Source extends StoredTarget(Some(Target.Kind.Source))
  case Article extends StoredTarget(Some(Target.Kind.Article))
  case Event extends StoredTarget(Some(Target.Kind.Event))
  case Place extends StoredTarget(Some(Target.Kind.Place))
  case Picture extends StoredTarget(Some(Target.Kind.Picture))
  case Goal extends StoredTarget(Some(Target.Kind.Goal))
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

  def item(kind: Target.Kind): StoredTarget = kind match
    case Target.Kind.Source  => Source
    case Target.Kind.Article => Article
    case Target.Kind.Event   => Event
    case Target.Kind.Place   => Place
    case Target.Kind.Picture => Picture
    case Target.Kind.Goal    => Goal
