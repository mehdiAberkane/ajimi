package app.ajimi.server

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * `ajimi-server serve` lance le serveur ; `ajimi-server token <carnet> <membre>` crée le jeton d'un membre
 * (affiché une seule fois) ; `ajimi-server revoke <carnet> <membre>` retire ses jetons.
 *
 * Réglages par variables d'environnement : `AJIMI_DATA` (dossier des données, `./data` par défaut),
 * `AJIMI_HOST` (`127.0.0.1` par défaut : derrière un reverse proxy qui fait le TLS), `AJIMI_PORT` (8080).
 */
fun main(args: Array<String>) {
    val data = Path.of(System.getenv("AJIMI_DATA") ?: "data")
    Files.createDirectories(data)
    val db = Database(data.resolve("ajimi.db"))
    when (args.firstOrNull()) {
        "serve" -> {
            val host = System.getenv("AJIMI_HOST") ?: "127.0.0.1"
            val port = System.getenv("AJIMI_PORT")?.toIntOrNull() ?: 8080
            embeddedServer(CIO, port = port, host = host) { ajimiServer(db, PhotoStore(data.resolve("photos"))) }.start(wait = true)
        }
        "token", "revoke" -> {
            val member = memberOf(args) ?: usage()
            if (args[0] == "token") {
                println(db.createToken(member))
            } else {
                println("${db.revoke(member)} jeton(s) retiré(s)")
            }
            db.close()
        }
        else -> usage()
    }
}

private fun memberOf(args: Array<String>): Member? {
    if (args.size != 3) return null
    val notebook = args[1].lowercase()
    val member = args[2].lowercase()
    return Member(notebook, member).takeIf { Ids.isNotebook(notebook) && Ids.isMember(member) }
}

private fun usage(): Nothing {
    System.err.println(
        """
        Usage :
          ajimi-server serve
          ajimi-server token <id du carnet> <id du membre>    crée un jeton (affiché une seule fois)
          ajimi-server revoke <id du carnet> <id du membre>   retire les jetons du membre
        """.trimIndent(),
    )
    exitProcess(2)
}
