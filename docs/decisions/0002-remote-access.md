# 0002: Remote access

- **Date:** 2026-12-24
- **Status:** Accepted: Tailscale's hosted service now, with a planned move to
  self-hosted Headscale later. The [prototype](../prototype-plan.md) still has to
  confirm that it works on every device.

## What we need

- Works without router access, from any network.
- Clients for macOS, Windows, Android and iPhone.
- A trusted HTTPS address, which Web Push and offline storage require.
- An address that stays the same when the server changes machines.
- The app is not exposed to the public internet.

## Decision: Tailscale now

**Why**

- No public server to rent, secure or update while the app is being built.
- [Free for up to six users](https://tailscale.com/blog/pricing-v4).
- Home machines usually
  [need no opened ports](https://tailscale.com/docs/reference/faq/firewall-ports).
- Traffic is encrypted between devices, and
  [Tailscale says it cannot read it](https://tailscale.com/security).
- Moving to Headscale later is a small job, because both use the same apps.

**What we accept for now**

- Tailscale runs the coordination server, which decides which devices may join.
  [Tailnet Lock](https://tailscale.com/kb/1226/tailnet-lock) can limit this by
  requiring our own devices to approve new ones.
- It [collects metadata](https://tailscale.com/privacy-policy): device names, IP
  addresses and connections.
- Sign-in depends on an outside account. Protect it with two-factor sign-in.
- If the service is down,
  [existing connections continue but new ones may fail](https://tailscale.com/docs/reference/coordination-server-down).

**Setup**

- Both possible server computers and every personal device join the network.
- Access rules let personal devices reach only the app's HTTPS port on the server
  computers, plus the backup connection between those computers.

### Rules that keep the move easy

- Use our own domain from the first day, never a `ts.net` address.
- Do not depend on Tailscale Services, Serve or Funnel. Headscale's documentation
  does not show them as supported.
- Keep app sign-in separate from Tailscale. Never use Tailscale identity to decide
  who a user is.
- Keep the server's private address in one setting, not in code.
- Keep access rules and setup steps in the repository, using example names only.

## Later: Headscale on our own hardware

[Headscale](https://headscale.net/stable/) is an open source replacement for
Tailscale's coordination server. Devices keep using the official Tailscale apps,
which [support a custom server](https://headscale.net/stable/usage/connect/apple/).

### Ready to move when

- The home connection has a
  [public IP address](https://headscale.net/stable/setup/requirements/).
- We control the router and can forward TCP 443, plus UDP 3478 if running our own
  relay. A Cloudflare Tunnel
  [will not work](https://headscale.net/stable/ref/integration/reverse-proxy/) as a
  substitute.
- The internet provider allows it.
- A small always-on computer is available for Headscale alone. Running it beside
  the Tailscale app is
  [not supported](https://headscale.net/stable/about/faq/).
- No move is expected soon.

A small rented server also works if the move becomes urgent before then. It would
hold no app data.

### Migration checklist

1. Read the current Headscale documentation and confirm it supports the installed
   app versions.
2. Install the official Debian package, not Docker, and give it its own name, such
   as `net.example.com`.
3. Isolate the machine from other home devices, and turn on automatic security
   updates.
4. Recreate and test the access rules.
5. Choose relays. Our own plus
   [Tailscale's as a backup](https://headscale.net/stable/ref/derp/) is the starting
   point.
6. Test with one computer and one phone. A device uses one network at a time, so
   remote access is interrupted while it switches.
7. Move the server computers, then point the app's domain at the new private
   address.
8. Move the remaining devices. Installed apps and local data should be unaffected.
9. Back up Headscale's database, keys and settings, and test a rebuild.
10. Keep the Tailscale network for two weeks as a way back, then delete it.

### Costs of moving

- We become responsible for a machine that is reachable from the internet.
- [Minor versions cannot be skipped](https://headscale.net/stable/setup/upgrade/)
  when upgrading.
- We found no mention of Tailnet Lock in Headscale's documentation. Someone who
  took over the machine could add a device, so app sign-in remains essential.
- We would still depend on Tailscale's apps.

## Other alternatives

| Option | Good | Bad |
|---|---|---|
| [NetBird](https://netbird.io/pricing) | Open source; free hosted plan for 5 users; includes its own apps | Self-hosting [also needs a public server and domain](https://docs.netbird.io/selfhosted/selfhosted-quickstart) |
| [ZeroTier](https://www.zerotier.com/pricing/) | Similar idea, established | Free plan limited to 10 devices; self-hosting is an enterprise feature |
| [WireGuard](https://www.wireguard.com/) | Simple and open | Needs a reachable address, so usually a rented server; manual setup |
| [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/) | Can work without an app on each device | Puts the sign-in page on the internet; Cloudflare decrypts web traffic in transit |

WireGuard's need for a reachable address and Cloudflare's decryption of traffic are
from general knowledge, not checked against official documentation.

## Web address: a domain we own

Installed apps, passkeys, push permissions and local data are tied to the web
address. A Tailscale address (`*.ts.net`) would have to change if we left
Tailscale, and every device would need setting up again. An owned domain can
point at the server whichever network tool is used. Headscale will also need a
domain for its own address.

**How it works**

- The app lives at one permanent subdomain, such as `hq.example.com`. The
  prototype uses a different one, such as `hq-test.example.com`, so test data and
  permissions never mix with real ones.
- Public DNS points that name at the server's **private** address. Outsiders can
  look the name up but cannot connect to it.
- A reverse proxy (Caddy) gets a free Let's Encrypt certificate using a temporary
  DNS record. This
  [works for servers not exposed to the internet](https://letsencrypt.org/docs/challenge-types/)
  and renews automatically.
- During a handover, the DNS record changes to the new machine if its private
  address is different.

**Rules**

- Turn on auto-renewal, two-factor sign-in and the transfer lock. Whoever controls
  the domain controls what installed apps load, so losing it is a security
  problem, not just an outage.
- The server's DNS token may edit only this domain's DNS records. Let's Encrypt
  [warns against broader credentials](https://letsencrypt.org/docs/challenge-types/).
  Ideally the domain is used for nothing else.
- Use a neutral name with no family name or location. Certificates are listed in
  [public logs](https://letsencrypt.org/docs/ct-logs/). A wildcard certificate
  [keeps subdomain names out of them](https://caddyserver.com/docs/automatic-https).
- Tie passkeys to the full app subdomain, not the whole domain.
- The repository uses `example.com`. The real domain is a private setting.
- DNS only: do not turn on a DNS provider's web proxy.

**The real app has no other address,** not even on the server computer. A local address
would skip HTTPS, and other websites open in a browser there could try to reach the app
through it. Copies for previews and browser tests do have a local address, so each has its
own database and answers only to its own name.

**Known problem:** some routers and DNS services
[block names that point to private addresses](https://tailscale.com/docs/reference/faq/dns-rebinding).
The usual fix is to use a different DNS service on the device. After a move,
Headscale could also
[supply the record itself](https://headscale.net/stable/ref/dns/) to connected
devices.
