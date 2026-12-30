from pathlib import Path
import subprocess as sp
from elftools.elf.elffile import ELFFile
base=Path(__file__).resolve().parent
src=base
elf=base/'test_wbus.elf'
compiler='arm-none-eabi-g++'
sp.run([str(compiler),'-mcpu=cortex-m4','-mthumb','-Os','-std=c++17','-fno-exceptions','-fno-rtti','-nostartfiles','-Wl,-Ttext=0x10000','-Wl,-e,tests','-I'+str(src),'-I'+str(base.parent/'Firmware'/'src'/'modules'),str(base/'webasto_test.cpp'),'-o',str(elf)],check=True)
from unicorn import Uc,UC_ARCH_ARM,UC_MODE_THUMB,UC_MODE_MCLASS
from unicorn.arm_const import UC_ARM_REG_R0,UC_ARM_REG_LR,UC_ARM_REG_SP
cases=['40 min + 159 keep-alives + stop + rollover','40 min refresh on ACK','busy MultiControl','bad checksum','lost keep-alive and unconfirmed stop','wired stop','passive listen then sleep','wake timeout','remote stop','MultiControl takeover','one-use token, expiry, altered profile','boot hold, 2 s threshold, hold once','single and double tap','cancel before start','missing echo','stuck bus']
cases+=['EN low before TX release','standby recovery with recessive TX first','idle for 24 hours across rollover','status and idle stop do not start UART']
cases+=['MultiControl keep-alive during wake, no start or stop','MultiControl starts after 499 ms quiet, no start or stop']
cases+=['app token bound to temperature and time', 'adjust active only, 120 min, wrong ACK', 'sample request only while active, timeout independent of keep', 'sample echo, length, expiry and no replay', 'keep window and MultiControl priority', 'local stop during query']
cases+=['USB gate, no repeat, no charge-only pairing','reject interrupted, cancelled and unauthenticated bonds','pairing timeout, USB heartbeat and rollover','v2 version query stays read-only']
cases+=['idle sensor across rollover, no heat','foreign bus traffic','line held low','local cancel','stop not transmitted','wake timeout, no heat','takeover at 499ms','local abort at 500ms','idle missing echo','late sensor reply','bad sensor XOR','explicit heat restarts quiet timer']
cases+=['R5 duplicate suppression and ring wrap','R5 restricted to three read operations','R5 rejects legacy and malformed direct frames','R5 leaves control confirmation intact','R5 compact queries']
cases+=['one authenticated startup frame only','20 minute limit and timer wrap','busy traffic never extends window','traffic resets continuous silence','heat after 17 s already quiet','partial idle probe and original deadline','line low and busy rejection','local stop cancels watch','remote stop without bus writes','expired credit ignored','traffic at handoff','explicit heat while measuring silence','no resume after timeout','active heat independent of watch limit','read resets observation','foreign traffic cancels pending read','full check after window']
cases+=['W447 triple INIT idle + 20 s cooldown', 'W447 triple INIT heat unchanged', 'W447 triple INIT after boot watch', 'idle foreign traffic reason', 'line not clear reason', 'wake echo timeout', 'init timeout', 'INIT repeats cannot extend deadline', 'invalid repeat XOR rejected', 'fragmented repeat expired', 'foreign control between repeats', 'ack missing', 'late INIT after MultiControl rejected', 'no sensor echo', 'sensor reply timeout', 'sensor checksum invalid', 'interruption during sample', 'invalid sensor voltage']
cases+=['hours idle','stored faults','empty memory','bad minute','false count','occupied bus','diagnostic XOR','diagnostic timeout','keepalive hours','keepalive faults','direct route only','LoRa recorder challenge, UTC validation, status opt-in and isolation']
cases+=['original panel takes over before our start','original cold external start, ACK and keepalive',
        'captured sensor read then direct heat','expiry during silence','panel traffic after read',
        'remote stop invalidates wake','local stop invalidates wake','unchanged watch credit',
        'watch traffic prevents reuse','short response never qualifies','reuse one ms before timeout across rollover',
        'panel at 16999 ms','line low after read','line low at TX','second read still wakes',
        'missing echo cannot confirm or retry heat','startup window expires during read','passive expiry returns to sleep']
cases+=['short, verified sample, heat and keep','short measurement only','missing wake echo',
        'short checksum','partial short','different negative reply','late short',
        'panel before probe','remote stop before probe','low before probe','probe timeout',
        'no probe echo','invalid sensor voltage','existing flame','unknown flame','split read-only short',
        'traffic after probe','short path timer wrap','20 minutes, no heat ACK','prefix noise',
        'wrong query index','sensor checksum','wired stop after probe','read-only short without sensor']
cases+=['short wake hours','short wake errors','short wake diagnostic collision','short wake diagnostic timeout',
        'power opt-in and captured 2000 W','read queue limits and timer rollover','keep priority over sample','sanitized BLE archive']
cases+=['combined reads single wake and cooldown','combined stop on traffic','combined local stop','combined second timeout','combined bad first reply','combined direct framing and wait']
fail=0
with elf.open('rb') as exe:
    e=ELFFile(exe)
    for i,name in enumerate(cases,1):
        m=Uc(UC_ARCH_ARM,UC_MODE_THUMB|UC_MODE_MCLASS)
        m.mem_map(0,0x100000)
        for seg in e.iter_segments():
            if seg['p_type']=='PT_LOAD':
                m.mem_write(seg['p_vaddr'],seg.data())
        m.reg_write(UC_ARM_REG_SP,0xf0000)
        m.reg_write(UC_ARM_REG_LR,0xe0001)
        m.reg_write(UC_ARM_REG_R0,i)
        m.emu_start(e.header.e_entry|1,0xe0000,count=16000000)
        rc=m.reg_read(UC_ARM_REG_R0)
        from unicorn.arm_const import UC_ARM_REG_PC
        assert m.reg_read(UC_ARM_REG_PC)==0xe0000
        print('FAIL line '+str(rc) if rc else 'PASS',name)
        fail+=int(rc!=0)
raise SystemExit(fail)
