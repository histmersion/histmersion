package com.histmersion
package domain.automation.agents.generation

enum Audience(private[generation] val marker: String) derives CanEqual:
  case Interactive extends Audience("interactive")
  case Headless extends Audience("headless")
  case Writer extends Audience("writer")

object Audience:
  private[generation] def marked(marker: String): Option[Audience] = values.find(_.marker == marker)
