"""끊김 시험용 프록시. /tmp/chajaga-offline 파일이 있으면 연결을 거절한다. AppFlowTests.test인터넷_끊김 이 쓴다.
실행: python3 mobile/ios/offline-proxy.py
"""
import asyncio
import os

OFF = "/tmp/chajaga-offline"


async def pipe(reader, writer):
    try:
        while data := await reader.read(65536):
            writer.write(data)
            await writer.drain()
    except OSError:
        pass
    finally:
        writer.close()


async def watch(*writers):
    # 이미 열린 연결도 끊어야 실제 끊김과 같다
    while not os.path.exists(OFF):
        await asyncio.sleep(0.2)
    for w in writers:
        w.close()


async def serve(reader, writer):
    head = await reader.readuntil(b"\r\n\r\n")
    host, port = head.split()[1].decode().rsplit(":", 1)
    if os.path.exists(OFF):
        writer.close()
        return
    up_reader, up_writer = await asyncio.open_connection(host, int(port))
    writer.write(b"HTTP/1.1 200 OK\r\n\r\n")
    cut = asyncio.create_task(watch(writer, up_writer))
    await asyncio.gather(pipe(reader, up_writer), pipe(up_reader, writer))
    cut.cancel()


async def main():
    server = await asyncio.start_server(serve, "127.0.0.1", 18999)
    await server.serve_forever()


asyncio.run(main())
