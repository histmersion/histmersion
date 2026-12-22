package com.histmersion
package domain.automation.managers.hints

import domain.automation.stored.{HintApprovalDocument, HintCheckpoints}

object HintStorage:
  def checkpoints: HintReading.Codecs = HintCheckpoints.codecs
  def approvals: HintBook.Codec = HintApprovalDocument.codec
