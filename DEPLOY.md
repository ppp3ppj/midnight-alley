# Deploying with Dokku

`git push dokku main` builds the [Dockerfile](Dockerfile) on the server: it compiles the Rust client to wasm,
builds the Clojure server into a jar, and serves both from one container (page, `client.wasm`, and the
`/ws` WebSocket on the same port). Local development does not change.

## One-time server setup

On a VPS with [Dokku installed](https://dokku.com/docs/getting-started/installation/), over SSH:

```sh
dokku apps:create midnight-alley
dokku builder:set midnight-alley selected dockerfile
dokku domains:set midnight-alley game.example.com      # your domain, DNS pointing at the server
dokku ps:scale midnight-alley web=1                     # the world lives in memory: keep exactly one instance

# HTTPS (the page then uses wss:// automatically)
sudo dokku plugin:install https://github.com/dokku/dokku-letsencrypt.git
dokku letsencrypt:set --global email you@example.com
dokku letsencrypt:enable midnight-alley
dokku letsencrypt:cron-job --add
```

Your SSH public key must be known to Dokku (`dokku ssh-keys:add`), otherwise the push is refused.

## Deploy

On your machine, once:

```sh
git remote add dokku dokku@<server-host>:midnight-alley
```

then for every deploy:

```sh
git push dokku main
```

No secrets are needed: the app has no credentials, so nothing goes in `dokku config:set` and nothing sensitive
belongs in the repo.

## How it fits together

| Piece | Where |
| --- | --- |
| Image build (wasm, uberjar, runtime) | `Dockerfile` |
| Port | `EXPOSE 5000`, `PORT=5000`; Dokku maps `http:80:5000` (`https:443:5000` with SSL) |
| Health check | `app.json` -> `GET /health` on port 5000 |
| WebSocket | `/ws`, proxied by Dokku's nginx without extra config |

Check a deploy: `dokku ports:report midnight-alley`, `dokku checks:report midnight-alley`, `dokku logs midnight-alley -t`.

A redeploy restarts the world (rats, food and the diary are in memory); connected browsers reconnect by themselves
after about 10 seconds of silence.

## Local development (unchanged)

```sh
./build.sh && cd server && lein run     # browser: http://localhost:8080
cd client && cargo run                  # desktop client against the running server
```

Test the exact image Dokku would run:

```sh
docker build -t midnight-alley .
docker run --rm -p 8080:5000 midnight-alley     # http://localhost:8080
```
