trait BookmarkService:
  def made: Bookmark
object BookmarkService:
  final class InMemory(site: Site) extends BookmarkService:
    def made = build(site = site, other = holder.site)
class Other(site: Site):
  def made = site.origin
