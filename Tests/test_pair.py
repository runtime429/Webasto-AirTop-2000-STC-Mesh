from pathlib import Path
import subprocess as sp
from tempfile import TemporaryDirectory
from elftools.elf.elffile import ELFFile
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_MODE_MCLASS
from unicorn.arm_const import UC_ARM_REG_LR, UC_ARM_REG_SP, UC_ARM_REG_R0, UC_ARM_REG_PC

base = Path(__file__).resolve().parent
for role in ['HELTEC_T114','SEEED_XIAO_NRF52840_KIT']:
    with TemporaryDirectory() as tmp:
        target = Path(tmp)/'test.elf'
        sp.run(['arm-none-eabi-g++','-mcpu=cortex-m4','-mthumb','-Os','-std=c++17',
                '-D'+role,'-fno-exceptions','-fno-rtti','-nostartfiles','-Wl,-Ttext=0x10000',
                '-Wl,-e,tests','-I'+str(base/'PairMock'),'-I'+str(base.parent/'Firmware/src/modules'),
                str(base/'test_pair.cpp'),'-o',str(target)],check=True)
        with target.open('rb') as exe:
            elf=ELFFile(exe)
            cpu=Uc(UC_ARCH_ARM,UC_MODE_THUMB|UC_MODE_MCLASS)
            cpu.mem_map(0,0x100000)
            for s in elf.iter_segments():
                if s['p_type']=='PT_LOAD':
                    cpu.mem_write(s['p_vaddr'],s.data())
            cpu.reg_write(UC_ARM_REG_SP,0xf0000)
            cpu.reg_write(UC_ARM_REG_LR,0xe0001)
            cpu.emu_start(elf.header.e_entry|1,0xe0000,count=2000000)
            assert cpu.reg_read(UC_ARM_REG_PC)==0xe0000
            rc=cpu.reg_read(UC_ARM_REG_R0)
            assert rc==0,(role, 'failed line',rc)
            print('PASS',role,'recording flag, USB, pairing, reboot, conflicts, changed identity and damaged storage')
