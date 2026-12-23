# Blizz SMP

Fabric mod for Minecraft 26.4.1 that adds gems with special powers. It only has to be installed on the server:
players join with a normal (unmodded) Minecraft. See [CLAUDE.md](CLAUDE.md) for build commands, gems and layout.

## Resource pack

Players without the mod need the resource pack to see the gem and book textures
(without it they see echo shards with the right names).

- Download: [blizz_smp-resourcepack.zip](resourcepack/blizz_smp-resourcepack.zip)
- SHA-1: `ee88c48a29f699504396a18809b6658f0a37c25d`

To make the server ask every player to install it, put this in `server.properties`:

```properties
resource-pack=https://raw.githubusercontent.com/tolobolo/blizz2/gems/resourcepack/blizz_smp-resourcepack.zip
resource-pack-sha1=ee88c48a29f699504396a18809b6658f0a37c25d
```

(Change `gems` to `main` in the URL once the gems branch is merged.)
The SHA-1 changes whenever a texture changes: `./gradlew build` writes the new one to
[resourcepack/blizz_smp-resourcepack.sha1](resourcepack/blizz_smp-resourcepack.sha1). Update it here and in
`server.properties` after every texture change.
