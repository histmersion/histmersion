package com.histmersion
package domain

import com.histmersion.domain.Title

final case class Described(key: ItemKey, title: Option[Title], state: RecordState)
