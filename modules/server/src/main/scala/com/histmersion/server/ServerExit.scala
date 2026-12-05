package com.histmersion.server

enum ServerExit derives CanEqual:
  case Stopped, Usage, Failed

  def code: Int = this match
    case Stopped => 0
    case Usage   => 1
    case Failed  => 3
