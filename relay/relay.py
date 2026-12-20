"""TLS rendezvous for LANChat. No location or chat database is kept by the relay."""
import asyncio, hmac, os, secrets, ssl

TENANT = os.environ["LANCHAT_TENANT"]
ADMIN_KEY = os.environ["LANCHAT_ADMIN_KEY"]
INVITE_KEY = os.environ["LANCHAT_INVITE_KEY"]
if min(len(ADMIN_KEY),len(INVITE_KEY)) < 24 or ADMIN_KEY == INVITE_KEY:
    raise ValueError("Use distinct random access keys, at least 24 characters each")
admin = None
pending = {}
MAX_PENDING = 64
MAX_CLIENTS = 200
active_clients = 0

async def answer(writer, text):
    writer.write((text+"\n").encode()); await writer.drain()

async def pipe(reader, writer):
    try:
        while data := await reader.read(65536):
            writer.write(data); await writer.drain()
    finally:
        if not writer.is_closing(): writer.close()

async def bridge(a_reader, a_writer, b_reader, b_writer):
    tasks=[asyncio.create_task(pipe(a_reader,b_writer)),asyncio.create_task(pipe(b_reader,a_writer))]
    try:
        _,rest=await asyncio.wait(tasks,return_when=asyncio.FIRST_COMPLETED)
        for task in rest: task.cancel()
        await asyncio.gather(*tasks,return_exceptions=True)
    finally:
        a_writer.close();b_writer.close()

async def handle(reader, writer):
    global admin,active_clients
    control=False
    try:
        raw=await asyncio.wait_for(reader.readline(), 8)
        if len(raw)>1024: return
        fields=raw.decode("utf-8").rstrip("\r\n").split("|")
        if len(fields) not in (3,4) or fields[1]!=TENANT:
            await answer(writer,"DENIED");return
        mode,_,key=fields[:3]
        if mode=="ADMIN" and len(fields)==3 and hmac.compare_digest(key,ADMIN_KEY):
            if admin is not None and not admin.is_closing():
                await answer(writer,"BUSY");return
            admin=writer;control=True
            await answer(writer,"OK")
            while await reader.read(64): pass
        elif mode=="USER" and len(fields)==3 and hmac.compare_digest(key,INVITE_KEY):
            if admin is None or admin.is_closing() or len(pending)>=MAX_PENDING or active_clients>=MAX_CLIENTS:
                await answer(writer,"UNAVAILABLE");return
            pair=secrets.token_urlsafe(24);future=asyncio.get_running_loop().create_future()
            pending[pair]=future
            try:
                await answer(admin,"PAIR|"+pair)
                b_reader,b_writer,done=await asyncio.wait_for(future,12)
            except (OSError, asyncio.TimeoutError):
                await answer(writer,"UNAVAILABLE");return
            finally:
                pending.pop(pair,None)
            active_clients+=1
            try:
                await answer(writer,"OK")
                await bridge(reader,writer,b_reader,b_writer)
            finally:
                active_clients-=1
                if not done.done(): done.set_result(None)
        elif mode=="BRIDGE" and len(fields)==4 and hmac.compare_digest(key,ADMIN_KEY):
            future=pending.get(fields[3])
            if not future or future.done(): await answer(writer,"DENIED");return
            done=asyncio.get_running_loop().create_future()
            await answer(writer,"OK")
            future.set_result((reader,writer,done))
            await done
        else: await answer(writer,"DENIED")
    except (OSError,ValueError,UnicodeError,asyncio.TimeoutError,asyncio.CancelledError):
        pass
    finally:
        if control and admin is writer: admin=None
        writer.close()
        try: await writer.wait_closed()
        except Exception: pass

async def main():
    context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version=ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(os.environ["LANCHAT_CERT"],os.environ["LANCHAT_KEY"])
    server=await asyncio.start_server(handle,os.environ.get("LANCHAT_BIND","0.0.0.0"),int(os.environ.get("LANCHAT_PORT","39443")),ssl=context,ssl_handshake_timeout=8,limit=65536)
    async with server: await server.serve_forever()

if __name__=="__main__": asyncio.run(main())
