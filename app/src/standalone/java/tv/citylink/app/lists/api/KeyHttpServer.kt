package tv.citylink.app.lists.api

internal class KeyReply(val json: String, val finish: Boolean = false)

/** Отдельный порт на время ввода ключа. Страница не имеет доступа к API списков. */
internal class KeyHttpServer(
    network: ListNetwork,
    private val asset: (String) -> ByteArray,
    private val submit: suspend (String) -> KeyReply,
) : LanHttpServer(network, port = 0, maxBody = 8 * 1024, maxClients = 6) {
    val url = origin

    override val pageHeaders =
        "Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; " +
            "connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n" +
            "Referrer-Policy: same-origin\r\nX-Frame-Options: DENY\r\nCross-Origin-Resource-Policy: same-origin\r\n"

    override fun checkHeaders(method: String, fields: Map<String, String>) {
        if ((method == "POST" || "origin" in fields) && fields["origin"] != origin ||
            fields["referer"]?.startsWith("$origin/") == false ||
            fields["sec-fetch-site"]?.let { it != "same-origin" && it != "none" } == true
        ) throw ListProblem(403, "Откройте адрес с экрана телевизора")
        if (method != "GET" && method != "POST") throw ListProblem(405, "Метод не поддерживается")
    }

    override suspend fun respond(request: ListRequest): LanResponse {
        if (request.method == "GET") {
            return when (request.target) {
                "/" -> LanResponse(asset("index.html"), "text/html")
                "/style.css" -> LanResponse(asset("style.css"), "text/css")
                "/secure.js", "/page.js" -> LanResponse(asset(request.target.drop(1)), "text/javascript")
                else -> throw ListProblem(404, "Страница не найдена")
            }
        }
        if (request.target != "/submit") throw ListProblem(404, "Страница не найдена")
        val result = submit(request.body)
        return LanResponse(result.json.toByteArray(), "application/json", finish = result.finish)
    }
}
