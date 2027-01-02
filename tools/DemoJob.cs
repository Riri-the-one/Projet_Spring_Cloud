using System;
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Microsoft.Win32.SafeHandles;

namespace TicketFlow
{
    // Private, unnamed job. Only handles returned by Process.Start are attached.
    public sealed class DemoJob : IDisposable
    {
        [StructLayout(LayoutKind.Sequential)]
        private struct ExtendedLimits
        {
            public long ProcessTime, JobTime;
            public uint Flags;
            public UIntPtr MinWorkingSet, MaxWorkingSet;
            public uint ProcessLimit;
            public UIntPtr Affinity;
            public uint Priority, Scheduling;
            public ulong Reads, Writes, Other, ReadBytes, WrittenBytes, OtherBytes;
            public UIntPtr ProcessMemory, JobMemory, PeakProcess, PeakJob;
        }

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern SafeFileHandle CreateJobObject(IntPtr attributes, string name);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool SetInformationJobObject(SafeFileHandle job, int kind, ref ExtendedLimits limits, int size);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool AssignProcessToJobObject(SafeFileHandle job, IntPtr process);

        private readonly SafeFileHandle handle = CreateJobObject(IntPtr.Zero, null);

        public DemoJob()
        {
            const int JobObjectExtendedLimitInformation = 9;
            const uint KillOnJobClose = 0x2000;
            var limits = new ExtendedLimits { Flags = KillOnJobClose };
            if (handle.IsInvalid || !SetInformationJobObject(handle, JobObjectExtendedLimitInformation,
                    ref limits, Marshal.SizeOf(limits))) {
                var error = new Win32Exception();
                handle.Dispose();
                throw error;
            }
        }

        public void Attach(Process child)
        {
            if (!AssignProcessToJobObject(handle, child.Handle)) throw new Win32Exception();
        }

        public void Dispose() { handle.Dispose(); }
    }
}
