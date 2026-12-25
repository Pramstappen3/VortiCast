import React, { useState } from 'react';
import { Outlet } from 'react-router-dom';
import { Sidebar } from './Sidebar';
import { TopNav } from './TopNav';
import { ChatPanel } from '../chat/ChatPanel';
import { Cyclone } from '../../types/cyclone';

interface LayoutProps {
  cyclones: Cyclone[];
  selectedCyclone: Cyclone | null;
  onSelectCyclone: (c: Cyclone) => void;
  onOpenStorm: (id: string) => Promise<void>;
  onRefresh?: () => void;
  isRefreshing?: boolean;
}

export const Layout: React.FC<LayoutProps> = ({
  cyclones,
  selectedCyclone,
  onSelectCyclone,
  onOpenStorm,
  onRefresh,
  isRefreshing,
}) => {
  const [mobileSidebarOpen, setMobileSidebarOpen] = useState(false);

  return (
    <div className="flex min-h-screen control-room bg-navy-950 text-slate-100 font-sans">
      {/* Sidebar */}
      <Sidebar
        isOpen={mobileSidebarOpen}
        onCloseMobile={() => setMobileSidebarOpen(false)}
      />

      {/* Main Content Area */}
      <div className="flex-1 flex flex-col min-w-0">
        <TopNav
          onOpenMobileSidebar={() => setMobileSidebarOpen(true)}
          cyclones={cyclones}
          selectedCyclone={selectedCyclone}
          onSelectCyclone={onSelectCyclone}
          onRefresh={onRefresh}
          isRefreshing={isRefreshing}
        />

        <main className="flex-1 p-4 lg:p-6 overflow-y-auto">
          <Outlet />
        </main>
      </div>

      <ChatPanel selectedCyclone={selectedCyclone} onOpenStorm={onOpenStorm} />
    </div>
  );
};
