package com.histmersion.domain.library.canary

enum Status:
  case Current, Contested

  def settled(statuses: List[Status]): List[Boolean] = statuses.map(status =>
    status match
      case Current => true
      case _       => false
  )
