import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { MapPin, MessageCircle, SendHorizontal, X } from 'lucide-react';
import { Cyclone } from '../../types/cyclone';
import { ApiError } from '../../services/api';
import { ChatAnswer, chatService } from '../../services/chatService';
import { cn } from '../../utils/cn';

interface ChatPanelProps {
  selectedCyclone: Cyclone | null;
  onOpenStorm: (id: string) => Promise<void>;
}

interface Entry {
  role: 'user' | 'assistant';
  content: string;
  failed?: boolean;
  aiGenerated?: boolean;
  storms?: ChatAnswer['storms'];
}

const EXAMPLES = [
  'Which storms were seen most recently?',
  'What is the forecast for this storm?',
  'Why did the forecast change?',
  'Strongest storm in the North Indian Ocean?',
  'What is a T-number?',
  'How accurate is VortiCast?',
];

export const ChatPanel: React.FC<ChatPanelProps> = ({ selectedCyclone, onOpenStorm }) => {
  const [open, setOpen] = useState(false);
  const [entries, setEntries] = useState<Entry[]>([]);
  const [question, setQuestion] = useState('');
  const [waiting, setWaiting] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const toggle = useRef<HTMLButtonElement>(null);
  const end = useRef<HTMLDivElement>(null);
  const navigate = useNavigate();

  useEffect(() => {
    if (open) input.current?.focus();
  }, [open]);

  useEffect(() => {
    end.current?.scrollIntoView({ block: 'nearest' });
  }, [entries, waiting]);

  const close = () => {
    setOpen(false);
    requestAnimationFrame(() => toggle.current?.focus());
  };

  const ask = async (text: string) => {
    const wanted = text.trim();
    if (!wanted || waiting) return;
    const history = entries.filter((e) => !e.failed).map(({ role, content }) => ({ role, content }));
    setEntries((old) => [...old, { role: 'user', content: wanted }]);
    setQuestion('');
    setWaiting(true);
    try {
      const reply = await chatService.ask(wanted, selectedCyclone?.id, history);
      setEntries((old) => [
        ...old,
        // The model is asked for plain text, but sometimes marks words as bold
        { role: 'assistant', content: reply.answer.replace(/\*\*/g, ''), aiGenerated: reply.ai_generated, storms: reply.storms },
      ]);
    } catch (err) {
      const message = err instanceof ApiError && err.status === 429 ? err.message : "The assistant couldn't be reached. Try again.";
      setEntries((old) => [...old, { role: 'assistant', content: message, failed: true }]);
    } finally {
      setWaiting(false);
      input.current?.focus();
    }
  };

  const openStorm = async (id: number) => {
    try {
      await onOpenStorm(String(id));
      navigate('/');
    } catch {
      setEntries((old) => [...old, { role: 'assistant', content: "That storm couldn't be opened.", failed: true }]);
    }
  };

  if (!open) {
    return (
      <button
        ref={toggle}
        onClick={() => setOpen(true)}
        className="fixed bottom-4 right-4 z-[1100] flex items-center gap-2 rounded-lg bg-cyan-500 hover:bg-cyan-400 text-navy-950 text-sm font-semibold px-4 py-2.5 shadow-panel outline-none focus-visible:ring-2 focus-visible:ring-cyan-200"
      >
        <MessageCircle className="h-4 w-4" />
        Ask VortiCast
      </button>
    );
  }

  return (
    <section
      aria-label="Ask VortiCast"
      onKeyDown={(e) => e.key === 'Escape' && close()}
      className="fixed inset-y-0 right-0 z-[1100] w-full max-w-[100vw] sm:w-[25rem] flex flex-col bg-navy-900 border-l border-slate-700 shadow-panel"
    >
      <header className="h-16 flex-shrink-0 px-4 flex items-center justify-between border-b border-slate-800">
        <div className="min-w-0">
          <h2 className="text-sm font-semibold text-slate-100">Ask VortiCast</h2>
          <p className="text-xs text-slate-400 truncate">
            {selectedCyclone ? `"This storm" means ${selectedCyclone.name}` : 'Questions about cyclones and forecasts'}
          </p>
        </div>
        <button onClick={close} aria-label="Close chat" className="p-2 text-slate-400 hover:text-slate-100 hover:bg-slate-800/60 rounded-lg">
          <X className="h-5 w-5" />
        </button>
      </header>

      <div className="flex-1 overflow-y-auto p-4 space-y-3" aria-live="polite">
        {entries.length === 0 && (
          <div className="space-y-2">
            <p className="text-sm text-slate-300">Ask about a storm by name, a forecast, or cyclones in general.</p>
            {EXAMPLES.map((example) => (
              <button
                key={example}
                onClick={() => ask(example)}
                className="block w-full text-left text-sm px-3 py-2 rounded-lg border border-slate-700 text-slate-300 hover:text-cyan-300 hover:border-cyan-500/60"
              >
                {example}
              </button>
            ))}
          </div>
        )}

        {entries.map((entry, i) => (
          <div key={i} className={cn('flex', entry.role === 'user' && 'justify-end')}>
            <div
              className={cn(
                'max-w-[90%] rounded-lg px-3 py-2 text-sm leading-relaxed whitespace-pre-wrap break-words',
                entry.role === 'user' ? 'bg-navy-700 text-slate-100' : 'bg-navy-950 border border-slate-800 text-slate-200',
                entry.failed && 'border-rose-500/40 text-rose-300'
              )}
            >
              {entry.aiGenerated === false && (
                <p className="text-xs text-amber-400 mb-1">The AI isn't available right now. Here is what the database holds:</p>
              )}
              {entry.content}
              {!!entry.storms?.length && (
                <div className="flex flex-wrap gap-2 mt-2">
                  {entry.storms.map((storm) => (
                    <button
                      key={storm.id}
                      onClick={() => openStorm(storm.id)}
                      className="inline-flex items-center gap-1 text-xs px-2 py-1 rounded border border-cyan-500/40 text-cyan-300 hover:bg-cyan-500/10"
                    >
                      <MapPin className="h-3 w-3" />
                      Show {storm.name} on the map
                    </button>
                  ))}
                </div>
              )}
            </div>
          </div>
        ))}
        {waiting && <p className="text-sm text-slate-400">Looking it up…</p>}
        <div ref={end} />
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          void ask(question);
        }}
        className="flex-shrink-0 border-t border-slate-800 p-3 space-y-2"
      >
        <div className="flex gap-2">
          <input
            ref={input}
            value={question}
            onChange={(e) => setQuestion(e.target.value)}
            maxLength={500}
            aria-label="Your question"
            placeholder="Ask a question"
            className="flex-1 min-w-0 bg-navy-950 border border-slate-700 rounded-lg px-3 py-2 text-sm text-slate-100 placeholder:text-slate-500 outline-none focus:border-cyan-500"
          />
          <button
            type="submit"
            disabled={waiting || !question.trim()}
            aria-label="Send question"
            className="px-3 rounded-lg bg-cyan-500 hover:bg-cyan-400 text-navy-950 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            <SendHorizontal className="h-4 w-4" />
          </button>
        </div>
        <p className="text-xs text-slate-400">
          AI can make mistakes. Not a warning system: follow your official weather service. Questions are sent to Groq, so leave out personal details.
        </p>
      </form>
    </section>
  );
};
