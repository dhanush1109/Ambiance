"""A virtual ambient controller for the Android emulator: same address, service and channels as the real one.

    python box.py [option ...]      (needs: pip install bumble; start the emulator first)

Options, any mix:
    nr | wr | any     takes only unanswered writes (as Cardi Magic sends them), only answered ones, or both
    deaf-nr           takes unanswered writes too, politely, and ignores them (only answered ones work)
    silent            never answers an answered write
    mic               starts in its own microphone mode, and there ignores colours until told to stop listening
    fragile           loses a command that comes less than 25 ms after the one before
    off               starts out of reach

Type into ctl.txt beside it (a line each): on, off, blink (loses its power for a second and forgets
everything, as when an engine starts), or any option above with + or - in front (+mic, -fragile).

lights.json says what the *lights* show, which is what matters; box.log every command and what became
of it. See README.md.
"""
import asyncio, os
import bumble.transport.android_netsim as ns
import bumble.gatt_server as gs
from bumble import att, hci
from bumble.device import Device
from bumble.gatt import Characteristic, CharacteristicValue, Service
from bumble.transport import open_transport

from lights_model import HERE, Lights, opts, say

ADDRESS = '7B:F7:38:62:BA:8A'
U = lambda n: f'0000{n}-0000-1000-8000-00805f9b34fb'
lights = Lights()
NAME = bytes([2, 1, 6, 13, 9]) + b'ATW-FWD-AAA6'  # a browser finds it by its name, not its address
NAME += bytes([3, 3, 0xe0, 0xff])  # and "Ambiance test" (-Pdesk) by its service
_Chip = ns.Chip
ns.Chip = lambda **k: _Chip(address=ADDRESS, **k)


async def main():
    async with await open_transport('android-netsim:name=ATW-FWD-AAA6') as t:
        say('joined the emulator radio')
        dev = Device.with_hci('ATW-FWD-AAA6', hci.Address(ADDRESS, hci.Address.PUBLIC_DEVICE_ADDRESS), t.source, t.sink)
        P = Characteristic.Properties
        props = P.WRITE if 'wr' in opts else P.WRITE_WITHOUT_RESPONSE if 'nr' in opts else P.WRITE | P.WRITE_WITHOUT_RESPONSE
        cmd = Characteristic(U('ffe2'), props, Characteristic.WRITEABLE, CharacteristicValue(write=lambda c, v: None))
        note = Characteristic(U('ffe1'), P.READ | P.NOTIFY, Characteristic.READABLE, b'\0')
        if 'real' in opts:  # as the one in the car says of itself (2026-12-30): both channels, never an answer
            opts.add('nr')
            cmd = Characteristic(U('ffe2'), P.WRITE_WITHOUT_RESPONSE | P.NOTIFY, Characteristic.WRITEABLE, CharacteristicValue(write=lambda c, v: None))
            note = Characteristic(U('ffe1'), P.WRITE_WITHOUT_RESPONSE | P.NOTIFY, Characteristic.WRITEABLE, CharacteristicValue(write=lambda c, v: None))
        dev.add_service(Service(U('ffe0'), [note, cmd]))

        answered, unanswered = gs.Server.on_att_write_request, gs.Server.on_att_write_command

        def on_request(self, bearer, request, *a, **k):
            if request.attribute_handle != cmd.handle:
                return answered(self, bearer, request, *a, **k)
            if 'silent' in opts:
                return say('SILENT  ', bytes(request.attribute_value).decode('ascii', 'replace'))
            if 'nr' in opts:
                lights.count['refused'] += 1
                say('REFUSED an answered write')
                return self.send_response(bearer, att.ATT_Error_Response(
                    request_opcode_in_error=request.op_code, attribute_handle_in_error=request.attribute_handle,
                    error_code=att.ATT_WRITE_NOT_PERMITTED_ERROR))
            lights.got(request.attribute_value, 'answered')
            self.send_response(bearer, att.ATT_Write_Response())

        def on_command(self, bearer, command, *a, **k):
            if command.attribute_handle == cmd.handle and 'wr' not in opts:
                lights.got(command.attribute_value, 'unanswered')

        gs.Server.on_att_write_request, gs.Server.on_att_write_command = on_request, on_command
        dev.on('connection', lambda c: (say('CONNECTED'), c.on('disconnection', lambda r: say('DISCONNECTED', r))))
        await dev.power_on()

        async def reach(on):
            if on:
                await dev.start_advertising(auto_restart=True, own_address_type=hci.OwnAddressType.PUBLIC, advertising_data=NAME)
            else:
                await dev.stop_advertising()
                for c in list(dev.connections.values()):
                    await c.disconnect()
            say('in reach' if on else 'out of reach')

        open(os.path.join(HERE, 'ctl.txt'), 'w').close()
        ctl = open(os.path.join(HERE, 'ctl.txt'))
        if 'off' not in opts:
            await reach(True)
        say('ready:', *sorted(opts))
        while True:
            l = ctl.readline().strip()
            if l in ('on', 'off'):
                await reach(l == 'on')
            elif l == 'blink':
                await reach(False)
                lights.forget()
                await asyncio.sleep(1)
                await reach(True)
            elif l == 'zero':
                lights.count = {k: 0 for k in lights.count}
                lights.save()
            elif l[:1] in '+-' and l:
                (opts.add if l[0] == '+' else opts.discard)(l[1:])
                say('now:', *sorted(opts))
                if l == '+mic':
                    lights.listening = True
                    lights.save()
            await asyncio.sleep(0.1)


asyncio.run(main())
