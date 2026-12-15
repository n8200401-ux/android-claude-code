"""Локальный интеграционный тест. Нужны Python 3.11+, amqtt 0.11.3 и Godot 4.3."""
import asyncio
import os
import tempfile

from amqtt.broker import Broker


async def run_pair():
    broker = Broker({
        "listeners": {"default": {"type": "ws", "bind": "127.0.0.1:18887"}},
        "plugins": {"amqtt.plugins.authentication.AnonymousAuthPlugin": {"allow_anonymous": True}},
    })
    await broker.start()
    players = {}
    try:
        with tempfile.TemporaryDirectory() as folder:
            for role in ("host", "guest"):
                players[role] = await asyncio.create_subprocess_exec(
                    os.getenv("GODOT", "godot"), "--headless", "--path", ".", "--max-fps", "30",
                    "--quit-after", "4000", "res://tools/test_coop.tscn", "--", "--autotest",
                    env=dict(os.environ, COOP_ROLE=role, COOP_DIR=folder),
                    stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.STDOUT,
                )
            logs = await asyncio.wait_for(asyncio.gather(*(p.communicate() for p in players.values())), 180)
            for (role, proc), (raw, _) in zip(players.items(), logs):
                log = raw.decode(errors="replace")
                if proc.returncode or "SCRIPT ERROR" in log or f"COOP_OK {role}" not in log:
                    raise RuntimeError(log)
                print(f"COOP_OK {role}")
    finally:
        for proc in players.values():
            if proc.returncode is None:
                proc.kill()
                await proc.wait()
        await broker.shutdown()


if __name__ == "__main__":
    asyncio.run(run_pair())
