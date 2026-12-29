"""This laptop playing the light controller over real Bluetooth, for real phones.

    .venv/Scripts/python tools/car-sim/laptop-box.py [nr|wr|any] [mic] [fragile] ...   (options as in box.py)

Windows gives it an address of its own, so only the desk build of Ambiance (gradlew -Pdesk) looks for it.
Type into ctl.txt: on, off, blink, zero, +option, -option.
"""
import asyncio, os, uuid

from winrt.windows.devices.bluetooth import BluetoothError
from winrt.windows.devices.bluetooth.genericattributeprofile import (
    GattCharacteristicProperties as P, GattLocalCharacteristicParameters, GattProtectionLevel, GattProtocolError,
    GattServiceProvider, GattServiceProviderAdvertisingParameters, GattWriteOption)
from winrt.windows.storage.streams import DataReader, DataWriter

from lights_model import HERE, Lights, opts, say

U = lambda n: uuid.UUID(f'0000{n}-0000-1000-8000-00805f9b34fb')


async def main():
    lights = Lights()
    loop = asyncio.get_running_loop()
    made = await GattServiceProvider.create_async(U('ffe0'))
    if made.error != BluetoothError.SUCCESS:
        raise SystemExit(f'this laptop will not act as a device: {made.error}')
    provider = made.service_provider

    how = P.WRITE if 'wr' in opts else P.WRITE_WITHOUT_RESPONSE if 'nr' in opts else P.WRITE | P.WRITE_WITHOUT_RESPONSE
    cp = GattLocalCharacteristicParameters()
    cp.characteristic_properties = how
    cp.write_protection_level = GattProtectionLevel.PLAIN
    cmd = (await provider.service.create_characteristic_async(U('ffe2'), cp)).characteristic
    np = GattLocalCharacteristicParameters()
    np.characteristic_properties = P.NOTIFY | P.READ
    np.read_protection_level = GattProtectionLevel.PLAIN
    w = DataWriter()
    w.write_byte(0)
    np.static_value = w.detach_buffer()
    await provider.service.create_characteristic_async(U('ffe1'), np)

    async def take(args, deferral):
        try:
            req = await args.get_request_async()
            if req is None:
                return
            r = DataReader.from_buffer(req.value)
            data = bytes(r.read_byte() for _ in range(r.unconsumed_buffer_length))
            answered = req.option == GattWriteOption.WRITE_WITH_RESPONSE
            if answered and 'silent' in opts:
                return say('SILENT  ', data.decode('ascii', 'replace'))
            lights.got(data, 'answered' if answered else 'unanswered')
            if answered:
                req.respond()
        finally:
            deferral.complete()

    def on_write(_, args):
        # claimed here and now: Windows forgets a write whose handler has returned without a deferral
        asyncio.run_coroutine_threadsafe(take(args, args.get_deferral()), loop)

    cmd.add_write_requested(on_write)

    ap = GattServiceProviderAdvertisingParameters()
    ap.is_connectable = True
    ap.is_discoverable = True
    provider.add_advertisement_status_changed(lambda s, a: say('advertising:', s.advertisement_status.name))

    here = [False]

    def reach(on):
        if on == here[0]: return  # Windows calls twice an error
        here[0] = on
        provider.start_advertising_with_parameters(ap) if on else provider.stop_advertising()
        say('in reach' if on else 'out of reach')

    open(os.path.join(HERE, 'ctl.txt'), 'w').close()
    ctl = open(os.path.join(HERE, 'ctl.txt'))
    if 'off' not in opts:
        reach(True)
    say('ready:', *sorted(opts))
    while True:
        l = ctl.readline().strip()
        if l in ('on', 'off'):
            reach(l == 'on')
        elif l == 'zero':
            lights.count = {k: 0 for k in lights.count}
            lights.save()
        elif l[:1] in '+-' and l:
            (opts.add if l[0] == '+' else opts.discard)(l[1:])
            if l == '+mic':
                lights.listening = True
                lights.save()
            say('now:', *sorted(opts))
        await asyncio.sleep(0.1)


asyncio.run(main())
