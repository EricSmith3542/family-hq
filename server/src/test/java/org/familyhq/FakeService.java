package org.familyhq;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.sun.net.httpserver.HttpServer;

/** Stands in for an outside service, so tests never contact the real one. */
public class FakeService implements AutoCloseable {

	/** @param target the path and everything after it */
	public record Request(String target, String authorization, String body) {
	}

	public record Reply(int status, String json) {
	}

	private final HttpServer server;

	private final List<Request> requests = new CopyOnWriteArrayList<>();

	private volatile Function<Request, Reply> answer = request -> new Reply(500, "{}");

	public FakeService() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			Request request = new Request(exchange.getRequestURI().toString(),
					exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			requests.add(request);
			Reply reply = answer.apply(request);
			byte[] body = reply.json().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(reply.status(), body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
	}

	public void answerWith(Function<Request, Reply> answer) {
		this.answer = answer;
		requests.clear();
	}

	public List<Request> requests() {
		return requests;
	}

	public String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@Override
	public void close() {
		server.stop(0);
	}

}
