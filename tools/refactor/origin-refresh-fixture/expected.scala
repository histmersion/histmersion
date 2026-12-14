trait BookmarkService:
  def restored(origin: Id[Origin])(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, Unit]
  def made: Bookmark
object BookmarkService:
  final class InMemory(site: Site) extends BookmarkService:
    private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def made = build(site = currentSite, other = holder.site)
class Other(site: Site):
  def made = site.origin
