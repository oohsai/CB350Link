"""A simulated CB350 meter. It behaves as docs/PROTOCOL.md describes the real one.

It prints what its LCD would show, and one line per button press that it sends.
Usage: meter.py [transport]     The default transport is the running Android emulator.
Type a button code (1 up, 2 down, 3 left, 4 right, 7 hold down) and Enter to press it.
Type 0 to turn the ignition off and on.
"""
import asyncio
import struct
import sys

from bumble.core import UUID, AdvertisingData
from bumble.device import Device, DeviceConfiguration, Peer
from bumble.gatt import Characteristic, CharacteristicValue, Service
from bumble.hci import Address, OwnAddressType
from bumble.keys import MemoryKeyStore
from bumble.transport import open_transport

NAME = b"HONDA BTU 2040\0\0"
VEHICLE_SERVICE = UUID("4D87B1EA-528B-4798-B002-E2E1442A2E86")
CURRENT_TIME_SERVICE = UUID.from_16_bits(0x1805)
CURRENT_TIME = UUID.from_16_bits(0x2A2B)
ICONS = {0x01: "phone", 0x02: "navigation", 0x04: "music", 0x08: "message"}


def say(text):
    print(text, flush=True)


class Meter:
    def __init__(self, transport):
        config = DeviceConfiguration(name="HONDA BTU 2040", address=Address("F0:F1:F2:F3:F4:F5"))
        self.device = Device.from_config_with_hci(config, transport.source, transport.sink)
        self.device.keystore = MemoryKeyStore()
        self.connection = None
        self.clock = "1:00"  # What the real clock shows after a battery change.
        self.icons = 0
        self.registered = set()
        self.phone_mode = False
        self.follows_clock = False

        notify = Characteristic.Properties.NOTIFY
        write = Characteristic.Properties.WRITE_WITHOUT_RESPONSE
        read = Characteristic.Properties.READ

        def fixed(uuid, value):
            return Characteristic(uuid, read, Characteristic.READABLE, value)

        self.assignment = Characteristic(
            "4F5FBE6B-474B-4820-833F-95BFBF525D9F", write | notify, Characteristic.WRITEABLE,
            CharacteristicValue(write=self.on_assignment))
        self.data = Characteristic(
            "D2E23443-F1AD-4293-A70B-A9FD163F7B00", write | notify, Characteristic.WRITEABLE,
            CharacteristicValue(write=self.on_data))
        self.buttons = Characteristic(
            "6C060578-D1D9-460A-B86F-EB97F01B2227", notify, Characteristic.READABLE, b"")
        self.device.add_services([
            Service(VEHICLE_SERVICE, [
                fixed("0AD39E0B-B78D-4252-9917-1AA31A915DA7", b"\x01"),
                fixed("5074E0E8-006F-41AC-AA0F-DE6E4649A830", b"\xf5\x03"),
            ]),
            Service("F0746E98-61D6-4570-BE7E-7635C65C21CB", [self.assignment]),
            Service("8536E103-6771-4D4B-9702-287CB5E1340F", [self.data, self.buttons]),
        ])
        self.device.on("connection", self.on_connection)

    async def start(self):
        await self.device.power_on()
        await self.advertise()
        say("meter: advertising")

    async def advertise(self):
        await self.device.start_advertising(
            advertising_data=bytes(AdvertisingData([
                (AdvertisingData.FLAGS, bytes([0x06])),
                (AdvertisingData.INCOMPLETE_LIST_OF_128_BIT_SERVICE_CLASS_UUIDS, bytes(VEHICLE_SERVICE)),
            ])),
            scan_response_data=bytes(AdvertisingData([(AdvertisingData.COMPLETE_LOCAL_NAME, NAME)])),
            own_address_type=OwnAddressType.PUBLIC,
            auto_restart=False)

    def show(self):
        lit = [name for bit, name in ICONS.items() if self.icons & bit]
        say(f"LCD: {self.clock} [{' '.join(lit)}]")

    def on_connection(self, connection):
        say("meter: connected")
        self.connection = connection
        self.registered.clear()
        self.phone_mode = False
        connection.on("disconnection", lambda _: asyncio.create_task(self.on_disconnection()))
        connection.on("pairing", lambda _: say("meter: paired"))
        asyncio.create_task(self.follow_phone_clock(connection))

    async def on_disconnection(self):
        say("meter: disconnected")
        self.connection = None
        self.icons = 0
        await asyncio.sleep(3)
        await self.advertise()

    async def follow_phone_clock(self, connection):
        """The meter sets its clock from the phone's Current Time Service."""
        async with Peer(connection) as peer:
            found = peer.get_characteristics_by_uuid(CURRENT_TIME)
            if not found:
                return say("meter: the phone has no clock service")
            self.set_clock(await found[0].read_value())
            if self.follows_clock:
                # A paired phone must remember the subscription, so the meter does not ask again.
                peer.gatt_client.notification_subscribers.setdefault(found[0].handle, set()).add(self.set_clock)
                return say("meter: expects clock changes as before")
            await peer.subscribe(found[0], self.set_clock)
            self.follows_clock = True
            say("meter: follows the phone clock")

    def set_clock(self, value):
        year, month, day, hour, minute, second = struct.unpack("<HBBBBB", value[:7])
        assert len(value) == 10 and 1 <= month <= 12 and 1 <= day <= 31 and hour < 24 and minute < 60 and second < 60
        self.clock = f"{hour % 12 or 12}:{minute:02d}"
        self.show()

    async def on_assignment(self, connection, value):
        if value == b"\x03":
            return say(f"meter: buttons registered: {sorted(self.registered)}")
        function = value[3]
        status = 13 if function in self.registered else 1
        self.registered.add(function)
        await self.device.notify_subscriber(connection, self.assignment, value[:3] + bytes([status]))

    async def on_data(self, connection, value):
        await self.device.notify_subscriber(connection, self.data, value[:2] + b"\x01")
        if value[0] == 0x03:
            self.icons = value[3]
            self.show()
        elif value[0] == 0x0A:
            await self.press(10)
            await self.press(9)
            self.phone_mode = True
            say("meter: phone mode")

    async def press(self, code):
        await self.device.notify_subscribers(self.buttons, bytes([code]))
        say(f"button: {code}")


async def main():
    async with await open_transport(sys.argv[1] if len(sys.argv) > 1 else "android-netsim") as transport:
        meter = Meter(transport)
        await meter.start()
        loop = asyncio.get_running_loop()
        while line := await loop.run_in_executor(None, sys.stdin.readline):
            if int(line):
                await meter.press(int(line))
            elif meter.connection:
                await meter.connection.disconnect()
        await transport.source.wait_for_termination()


if __name__ == "__main__":
    asyncio.run(main())
