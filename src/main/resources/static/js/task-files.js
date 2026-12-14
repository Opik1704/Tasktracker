for (const picker of document.querySelectorAll('[data-file-picker]')) {
    const input = picker.querySelector('input[type="file"]');
    const list = picker.querySelector('[data-file-list]');
    const modal = picker.closest('.modal');
    let previews = [];

    function render() {
        previews.forEach(url => URL.revokeObjectURL(url));
        previews = [];
        list.replaceChildren();

        Array.from(input.files).forEach((file, index) => {
            const row = document.createElement('li');
            row.className = 'list-group-item d-flex gap-2 align-items-center';
            const name = document.createElement('span');
            name.className = 'flex-grow-1 text-break';
            name.textContent = file.name;
            if (['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
                const thumbnail = document.createElement('img');
                thumbnail.alt = '';
                thumbnail.width = 48;
                thumbnail.className = 'img-thumbnail';
                thumbnail.src = URL.createObjectURL(file);
                previews.push(thumbnail.src);
                row.append(thumbnail);
            }
            const remove = document.createElement('button');
            remove.type = 'button';
            remove.className = 'btn btn-sm btn-outline-secondary';
            remove.textContent = 'Убрать';
            remove.setAttribute('aria-label', 'Убрать ' + file.name);
            remove.addEventListener('click', () =>
                setFiles(Array.from(input.files).filter((_, position) => position !== index)));
            row.append(name, remove);
            list.append(row);
        });
    }

    function setFiles(files) {
        const selection = new DataTransfer();
        Array.from(files).forEach(file => selection.items.add(file));
        input.files = selection.files;
        render();
    }

    input.addEventListener('change', render);
    picker.addEventListener('dragover', event => event.preventDefault());
    picker.addEventListener('drop', event => {
        event.preventDefault();
        setFiles([...input.files, ...event.dataTransfer.files]);
    });
    (modal ?? picker).addEventListener('paste', event => {
        const files = event.clipboardData?.files;
        if (files?.length) {
            event.preventDefault();
            setFiles([...input.files, ...files]);
        }
    });
    modal?.addEventListener('hidden.bs.modal', () => setFiles([]));
}
