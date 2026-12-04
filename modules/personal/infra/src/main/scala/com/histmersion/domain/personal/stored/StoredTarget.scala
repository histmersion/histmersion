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
