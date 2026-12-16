package com.histmersion
package domain.media.links

import domain.kernel.entity.Id
import util.identity.Record

final case class AssetLinkPlan(folded: Map[Id[Record], Id[Record]])

object AssetLinkPlan:
  enum Target derives CanEqual:
    case Referable(uid: Id[Record])
    case Label(key: AssetLink.Key)

  final case class Link(
      uid: Id[Record],
      asset: Id[Record],
      relation: AssetLink.Relation,
      kind: AssetLink.Kind,
      target: Target
  )

  def reconcile(
      local: Vector[Link],
      incoming: Vector[Link],
      folded: Map[Id[Record], Id[Record]]
  ): AssetLinkPlan =
    val ordered = local.sortWith((a, b) => a.uid.precedes(b.uid))
    val result = Map.newBuilder[Id[Record], Id[Record]]
    result ++= folded
    incoming.foreach { link =>
      folded.get(link.asset).foreach { asset =>
        val target = link.target match
          case Target.Referable(uid)   => Target.Referable(folded.getOrElse(uid, uid))
          case label @ Target.Label(_) => label
        ordered
          .find(value =>
            value.asset == asset && value.relation == link.relation && value.kind == link.kind && value.target == target
          )
          .foreach(value => result += link.uid -> value.uid)
      }
    }
    AssetLinkPlan(result.result())
