# PrivateChest 3.1.1

A security and reliability update. Updating is recommended for every server, on any version.

---

## Updating from 3.1 or 3.0

Drop in the new jar and restart. There are no new options or messages, and nothing to convert.

---

## Protection bypasses closed

- **Signs between two owners.** Breaking a `[Private]` sign that stood next to your own container and
  someone else's could unlock theirs as well. Only the containers you own are released now.
- **Double chests on a chunk border.** Placing a chest against a locked one in the neighbouring chunk
  joined them into a double chest that could be opened from the new half.
- **Disabled container types.** `config.yml` promises that adding a type to `containers.disabled` keeps
  existing protections. They were kept in the data, but no longer enforced: anyone could open or break
  those containers. They are enforced again, and their owners can still unlock and rename them.
- **Copper golems** (Minecraft 1.21.9+) can no longer move items in or out of locked containers. This
  follows `hopper-protection.allow-hopper-access` and needs Paper, Folia or a fork of them. Spigot gives
  plugins no way to stop a golem.

## Data safety

- **Worlds with a dot in their name** (`world.old`) lost their protections on every restart when using
  YAML storage. They are now read correctly, and records still present in `data.yml` are recovered on the
  first start.
- **A damaged `data.yml`** was treated as empty and then overwritten. The plugin now leaves the file
  untouched, explains the error in the console and stays disabled until it is fixed. Containers are not
  protected while the plugin is disabled, so check the console if it does not start.
- **A syntax error in `config.yml` or `messages.yml`** caused the whole file to be replaced with defaults.
  The file is now left alone and defaults are used until it is fixed.
- `/privatechest migrate` no longer misses changes made while the migration is running on Folia.

## Performance

- Hopper transfers no longer copy the contents of the containers involved in order to identify them.
- Locking a double chest hashes the password once instead of twice.
- Names of offline players are remembered for ten minutes instead of being looked up on every denied
  click and every keystroke of tab completion.

## Folia

- Two regions locking and unlocking at the same moment could leave a container out of the protection
  index, and therefore unprotected until the next restart.
- Settings changed with `/privatechest reload` are seen by every region immediately.
- bStats updated to 3.2.1, which supports Folia.

## Other fixes

- The periodic cleanup always examined the same chunks on servers with more than `max-chunks-per-pass`
  of them. Each pass now continues where the last one stopped.
- `/renamecontainer` names both halves of a double chest, so the name shows whichever side is used.
- Bedrock: long messages keep their colour as well as their formatting when they wrap to a new line.
- Commands and container types are recognised on machines set to Turkish and similar locales.

## Compatibility

Minecraft 1.16.5 through 26.4.1, on Spigot, Paper, Folia and their forks. Java 8 or newer, or whatever your
server version requires. Tested on real Paper 1.16.5, Paper 26.4.1 and Folia 26.3 servers.
