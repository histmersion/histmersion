package com.histmersion
package domain

final case class ItemRef(kind: ItemKind, key: ItemKey, uid: Option[ItemUid])
