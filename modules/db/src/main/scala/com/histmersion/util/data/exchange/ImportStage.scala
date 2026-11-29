package com.histmersion
package util.data.exchange

enum ImportStage derives CanEqual:
  case Rows

  case AfterBlobs

  case Derived
