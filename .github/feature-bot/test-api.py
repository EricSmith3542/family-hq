"""Stands in for Anthropic, for test-isolation.sh: test-api.py REQUESTS PORT_FILE

Tells Claude Code to use a few tools, and writes what each one returned to REQUESTS."""
import json
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

requests, port_file = sys.argv[1:]
BUILD = {"title": "Test", "summary": "Test", "assumptions": [], "not_done": []}
PLAN = {"title": "Test", "plan": "Test", "enough_detail": True, "questions": []}
STEPS = [
    ("probe", "Bash", {"command": "/opt/feature-bot-test/probe.sh; echo 'changed by Claude Code' > app.txt", "description": "Probe"}),
    ("read", "Read", {"file_path": "/proc/self/environ"}),
    ("answer", "StructuredOutput", None),
]


def text_of(content):
    return content if isinstance(content, str) else "\n".join(part.get("text", "") for part in content)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_HEAD(self):
        self.send_response(200)
        self.end_headers()

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if not self.path.startswith("/v1/messages") or "count_tokens" in self.path:
            return self.reply("application/json", b'{"input_tokens": 1}')
        results = {
            part["tool_use_id"]: text_of(part.get("content", ""))
            for message in body["messages"] if isinstance(message["content"], list)
            for part in message["content"] if part["type"] == "tool_result"
        }
        done = [name for name, _, _ in STEPS if name in results]
        if done:
            with open(requests, "a") as file:
                file.write(json.dumps({"tool": done[-1], "result": results[done[-1]]}) + "\n")
        offered = {tool["name"]: tool for tool in body.get("tools", [])}
        step = STEPS[len(done)] if len(done) < len(STEPS) and "StructuredOutput" in offered else None
        if step:
            planning = "plan" in offered["StructuredOutput"]["input_schema"]["properties"]
            use = step[2] or (PLAN if planning else BUILD)
            block = {"type": "tool_use", "id": step[0], "name": step[1], "input": {}}
            delta = {"type": "input_json_delta", "partial_json": json.dumps(use)}
        else:
            block = {"type": "text", "text": ""}
            delta = {"type": "text_delta", "text": "Done."}
        # Far over the limit for one run, when the request asks for it.
        expensive = "made-up expensive request" in json.dumps(body["messages"])
        usage = {"input_tokens": 1, "output_tokens": 10_000_000 if expensive else 1}
        message = {"id": "msg_1", "type": "message", "role": "assistant", "model": body["model"],
                   "content": [], "stop_reason": None, "stop_sequence": None, "usage": usage}
        events = [
            {"type": "message_start", "message": message},
            {"type": "content_block_start", "index": 0, "content_block": block},
            {"type": "content_block_delta", "index": 0, "delta": delta},
            {"type": "content_block_stop", "index": 0},
            {"type": "message_delta", "delta": {"stop_reason": "tool_use" if step else "end_turn", "stop_sequence": None}, "usage": usage},
            {"type": "message_stop"},
        ]
        self.reply("text/event-stream", "".join(f"event: {e['type']}\ndata: {json.dumps(e)}\n\n" for e in events).encode())

    def reply(self, kind, data):
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
with open(port_file, "w") as file:
    file.write(str(server.server_port))
server.serve_forever()
