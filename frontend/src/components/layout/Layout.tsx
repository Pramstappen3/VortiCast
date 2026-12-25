import React, { useEffect, useRef, useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import { Sidebar } from './Sidebar';
import { TopNav } from './TopNav';
import { ChatPanel } from '../chat/ChatPanel';
import { Cyclone } from '../../types/cyclone';
import { PredictionUpdateDelta } from '../../types/prediction';
import { AuthUser } from '../../services/authService';

interface LayoutProps {
  selectedCyclone: Cyclone | null;
  onOpenStorm: (id: string) => Promise<void>;
  onRefresh?: () => void;
  isRefreshing?: boolean;
  connected: boolean;
  updates: PredictionUpdateDelta[];
  user: AuthUser | null;
}

export const Layout: React.FC<LayoutProps> = ({
  selectedCyclone,
  onOpenStorm,
  onRefresh,
  isRefreshing,
  connected,
  updates,
  user,
}) => {
  const [mobileSidebarOpen, setMobileSidebarOpen] = useState(false);
  const content = useRef<HTMLElement>(null);
  const { pathname } = useLocation();

  // Every page starts at its top
  useEffect(() => {
    content.current?.scrollTo(0, 0);
    window.scrollTo(0, 0);
  }, [pathname]);

  return (
    // On a computer the menu and the content scroll separately. On a phone the page scrolls.
    <div className="flex min-h-screen lg:h-screen lg:overflow-hidden control-room bg-navy-950 text-slate-100 font-sans">
      {/* Sidebar */}
      <Sidebar
        isOpen={mobileSidebarOpen}
        onCloseMobile={() => setMobileSidebarOpen(false)}
      />

      {/* Main Content Area */}
      <div className="flex-1 flex flex-col min-w-0">
        <TopNav
          onOpenMobileSidebar={() => setMobileSidebarOpen(true)}
          selectedCyclone={selectedCyclone}
          onOpenStorm={onOpenStorm}
          onRefresh={onRefresh}
          isRefreshing={isRefreshing}
          connected={connected}
          updates={updates}
          user={user}
        />

        <main ref={content} className="flex-1 lg:min-h-0 p-4 lg:p-6 overflow-y-auto">
          <Outlet />
        </main>
      </div>

      <ChatPanel selectedCyclone={selectedCyclone} onOpenStorm={onOpenStorm} />
    </div>
  );
};
