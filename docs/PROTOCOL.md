# CB350 meter protocol

These are the parts of Honda's RoadSync Bluetooth protocol that CB350Link uses.

Sources:

- **[HL]** [Handlebar Link](https://github.com/Massacre80/handlebar-link/blob/main/docs/protocol/SAB_PROTOCOL.md):
  tests on a CB350RS meter (series code `03F5`, firmware 10.01) with an Android phone, November 2026.
- **[SL]** [ScooterLink](https://github.com/gdorgian/ScooterLink/blob/main/docs/PROTOCOL.md): tests on a PCX125 with an iPhone.
- **[OS]** [OpenSAB](https://github.com/subenoeva/OpenSAB): a log from another RoadSync bike.
- **[OM]** [H'ness CB350 owner's manual](https://www.team-bhp.com/forum/attachments/motorbikes/2121365d1613225607-smurfy-my-honda-cb350-ownership-review-om_hness_cb350.pdf), pages 19 and 27.

CB350Link itself has not been tested on a bike yet.

## Connection

- The link is Bluetooth Low Energy. The phone is the central.
- The meter advertises as `HONDA BTU xxxx`, followed by two NUL characters. Remove them before you compare names. [HL]
- It advertises the Vehicle Information service. [HL]

| Service | Characteristic | UUID | Use |
|---|---|---|---|
| Vehicle information | | `4D87B1EA-528B-4798-B002-E2E1442A2E86` | |
| | Display capability | `0AD39E0B-B78D-4252-9917-1AA31A915DA7` | read: `01` = icons only [HL] |
| | Switch type | `DDD14E97-636D-4338-A798-94CF7CE13667` | read: `00` [HL] |
| | Series code | `5074E0E8-006F-41AC-AA0F-DE6E4649A830` | read: `F5 03` [HL] |
| Assignment | | `F0746E98-61D6-4570-BE7E-7635C65C21CB` | |
| | Control | `4F5FBE6B-474B-4820-833F-95BFBF525D9F` | write without response, notify |
| Data | | `8536E103-6771-4D4B-9702-287CB5E1340F` | |
| | Control | `D2E23443-F1AD-4293-A70B-A9FD163F7B00` | write without response, notify |
| | Buttons | `6C060578-D1D9-460A-B86F-EB97F01B2227` | notify |
| Firmware update | | `0EA1BD92-5C48-41AD-9B8F-70DA1BD08F35` | **never write** |

## Setup on every connection

1. Turn on notifications for Assignment Control, Data Control and Buttons.
2. Write the ten button frames to Assignment Control. Wait for the result of each frame before you send the next.
3. Write `03` to end the setup.
4. Write `0A <id>` to Data Control to request phone mode. The meter answers on Buttons with `0A`, then `09`. [HL]

Frame for a button: `01 <id low> <id high> <function> 02`.
Volume up and down use `01 <id low> <id high> 05|06 01 07 80|81 00`.

Result: `01 <id low> <id high> <status>`. Status `01` is OK and `0D` is "already registered". Other values are errors.

The security service has a key exchange (see [SL]). The CB350RS accepts the setup, the buttons and phone mode without it. [HL]

## Buttons

One byte per press:

| Byte | CB350 switch |
|---|---|
| `01` | up |
| `02` | down |
| `03` | left |
| `04` | right |
| `07` | hold down |
| `08` | hold left, in phone mode |
| `09` | phone mode is on |
| `0A` | phone mode is off |

Hold up sends nothing. The meter keeps hold right for itself. [HL]

## Clock

The meter sets its clock from the phone. The phone must offer the standard Current Time service (`1805`):

- `2A2B` Current Time: read and notify, 10 bytes.
- `2A0F` Local Time Information: read, 2 bytes. The second byte is always 0.

The meter reads the time as soon as it connects. [HL] On another RoadSync bike, the meter also asks for a notification
when the time changes. [OS] The clock is a 12-hour display, and its first digit can only be 1. [OM]

CB350Link sends the digits that you choose as the time. It sends them again every 20 seconds, because the clock runs by
itself.

## Icons

Write `03 <id> 00 <icons>` to Data Control. The meter shows these icons and turns the others off.
`<icons>` is the sum of:

| Value | Icon | On the CB350 LCD [OM] |
|---|---|---|
| `01` | phone | yes |
| `02` | navigation | yes |
| `04` | music | yes |
| `08` | message | yes |
| `10` | mute | no segment |
| `20` | no network | no segment |

Receipt on Data Control: `03 <id> <status>`. Status `01` is OK.

[HL] found this command in the RoadSync Android app, which sends it to the CB350. [HL] does not report a test of it on
the bike.

## Not known

- Whether the CB350 accepts clock changes during a ride, or only when it connects.
- Whether the icons work outside phone mode.
- Whether other model years or firmware versions need the key exchange.
- Whether the variant with series code `0365` uses the same protocol.
