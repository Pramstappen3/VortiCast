import React from 'react';
import { AlertTriangle, RefreshCw } from 'lucide-react';
import { Button } from './Button';

interface ErrorBoundaryProps {
  children: React.ReactNode;
}

interface ErrorBoundaryState {
  hasError: boolean;
  errorMessage: string | null;
}

export class ErrorBoundary extends React.Component<ErrorBoundaryProps, ErrorBoundaryState> {
  constructor(props: ErrorBoundaryProps) {
    super(props);
    this.state = { hasError: false, errorMessage: null };
  }

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    return {
      hasError: true,
      errorMessage: error?.message || 'An unexpected rendering error occurred.',
    };
  }

  componentDidCatch(error: Error, errorInfo: React.ErrorInfo): void {
    console.error('VortiCast UI ErrorBoundary caught an error:', error, errorInfo);
  }

  handleReset = (): void => {
    this.setState({ hasError: false, errorMessage: null });
  };

  render(): React.ReactNode {
    if (this.state.hasError) {
      return (
        <div className="min-h-screen bg-navy-950 flex items-center justify-center p-6 text-slate-100">
          <div className="bg-navy-900 border border-rose-500/40 rounded-xl p-6 max-w-md w-full text-center space-y-4 shadow-panel">
            <AlertTriangle className="h-10 w-10 text-rose-400 mx-auto" />
            <div>
              <h2 className="text-lg font-bold text-slate-100">Dashboard Rendering Error</h2>
              <p className="text-xs text-slate-400 mt-1">
                {this.state.errorMessage || 'A component failed to render safely.'}
              </p>
            </div>
            <div className="flex gap-2">
              <Button
                variant="primary"
                size="md"
                icon={<RefreshCw className="h-4 w-4" />}
                onClick={this.handleReset}
                className="w-full"
              >
                Recover View
              </Button>
            </div>
          </div>
        </div>
      );
    }

    return this.props.children;
  }
}

