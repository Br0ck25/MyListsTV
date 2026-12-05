package tv.myliststv.launcher

import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * A Stremio-style addon on this computer, answering from saved samples, so the tests that load Home, search and a title page need no live server.
 * [name] is what the manifest calls it ("My Lists" stands in for the default addon). Close it when the test ends.
 */
class FakeAddon(private val name: String) : AutoCloseable {
    private val server = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${server.localPort}/manifest.json"

    private val manifest = """{"id":"test.${name.lowercase().replace(' ', '-')}","version":"1.0.0","name":"$name","resources":["catalog","meta"],"types":["movie","series"],"idPrefixes":["tt"],
        "catalogs":[{"type":"movie","id":"top","name":"Popular","extra":[{"name":"search"},{"name":"skip"}]},{"type":"series","id":"top","name":"Popular","extra":[{"name":"search"},{"name":"skip"}]}]}"""
    private val metas = listOf("tt0133093" to "The Matrix", "tt0234215" to "The Matrix Reloaded", "tt0242653" to "The Matrix Revolutions", "tt1160419" to "Dune")
    private fun catalog(type: String) = """{"metas":[${metas.joinToString(",") { (id, n) -> """{"id":"$id","type":"$type","name":"$n"}""" }}]}"""
    private fun meta(id: String) = metas.firstOrNull { it.first == id }?.let { (i, n) -> """{"meta":{"id":"$i","type":"movie","name":"$n","description":"A sample title.","year":"1999"}}""" }

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) try {
                val c = server.accept()
                thread(isDaemon = true) {
                    c.use {
                        val path = java.net.URLDecoder.decode(c.getInputStream().bufferedReader().readLine().split(' ')[1].substringBefore('?'), "UTF-8")
                        val body = when {
                            path == "/manifest.json" -> manifest
                            path.startsWith("/catalog/") -> catalog(path.split('/')[2])
                            path.startsWith("/meta/") -> meta(path.substringAfterLast('/').removeSuffix(".json"))
                            else -> null
                        }
                        val b = (body ?: "").toByteArray()
                        c.getOutputStream().apply { write("HTTP/1.1 ${if (body != null) "200 OK" else "404 Not Found"}\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    override fun close() = server.close()
}
